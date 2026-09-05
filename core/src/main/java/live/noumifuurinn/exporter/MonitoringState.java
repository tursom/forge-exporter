package live.noumifuurinn.exporter;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.ToDoubleFunction;

/**
 * 单次启动周期的采集实现，集中管理私有注册表、JVM 绑定器、世界指标和玩家保留记录。
 * 本对象关闭后不再复用，由 ExporterRuntime 在重启时重新创建。
 * 实例锁保护世界和玩家集合、注册表成员的变更及关闭过程；Gauge 求值在锁外进行，
 * 通过不可变快照及 volatile 字段读取数据。tick 窗口使用自己的锁，避免与目录 I/O 耦合。
 */
final class MonitoringState implements AutoCloseable {
    // 保留期用单调时钟的纳秒差计算，不受系统日期或时区调整影响。
    private static final long OFFLINE_RETENTION = TimeUnit.MINUTES.toNanos(5);
    private final ExporterSettings settings;
    private final LongSupplier nanoTime;
    private final PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    private final List<AutoCloseable> binders = new ArrayList<>();
    private final Map<List<String>, WorldMeters> worlds = new HashMap<>();
    private final Map<UUID, PlayerMeter> players = new HashMap<>();
    private final TickStatistics ticks;
    // 使不获取本对象锁的 tick/scrape 入口可见关闭状态；不是等待在途调用结束的屏障。
    private volatile boolean closed;

    /** settings 为本轮不可变配置，nanoTime 返回单调纳秒值，并建立 TPS 的初始时间基准。 */
    MonitoringState(ExporterSettings settings, LongSupplier nanoTime) {
        this.settings = settings;
        this.nanoTime = nanoTime;
        ticks = new TickStatistics(nanoTime.getAsLong());
    }

    /**
     * 由运行时在发布本对象前调用一次，先配置统一前缀和标签，再按开关注册指标。
     * tick 耗时 Gauge 直接导出纳秒数，不使用会自动转换为秒的 Timer。
     */
    void start() {
        registry.config().meterFilter(new MeterFilter() {
            @Override
            public Meter.Id map(Meter.Id id) {
                return id.withName(settings.getPrefix() + id.getName());
            }
        });
        List<Tag> tags = new ArrayList<>();
        settings.getTags().forEach((key, value) -> tags.add(Tag.of(key, value)));
        registry.config().commonTags(tags);
        if (enabled("processor")) { bind(new ProcessorMetrics()); }
        if (enabled("gc")) {
            // 先在执行模组初始化的线程触发 Timer 及相关实现类的加载，再注册 GC 通知监听。
            // GC 通知由 JVM 线程异步回调，其类加载上下文可能不同；提前加载可避免首次
            // GC 回调才触发模组依赖类加载。临时 Timer 随即移除，不向抓取结果泄漏预热序列。
            registry.remove(registry.timer("exporter.gc.warmup"));
            bind(new JvmGcMetrics());
        }
        if (enabled("memory")) { bind(new JvmMemoryMetrics()); }
        if (enabled("threads")) { bind(new JvmThreadMetrics()); }
        String[] keys = {"tickDurationAverage", "tickDurationMax", "tickDurationMedian", "tickDurationMin"};
        String[] names = {"average", "max", "median", "min"};
        for (int i = 0; i < keys.length; i++) {
            final int statistic = i;
            if (enabled(keys[i])) {
                Gauge.builder("tick.duration." + names[i], ticks, value -> value.duration(statistic))
                        .register(registry);
            }
        }
        if (enabled("tps")) {
            Gauge.builder("tps", ticks, TickStatistics::tps)
                    .description("Server TPS (ticks per second)").register(registry);
        }
    }

    private boolean enabled(String key) {
        return settings.isMeterEnabled(key);
    }

    /** 先记下可关闭的绑定器，再绑定指标，使绑定中途失败时也能尝试移除监听等资源。 */
    private void bind(MeterBinder binder) {
        if (binder instanceof AutoCloseable) {
            binders.add((AutoCloseable) binder);
        }
        binder.bindTo(registry);
    }

    /** 接收单次 tick 的纳秒耗时；关闭后忽略，以注入时钟提供时间基准，窗口同步由 TickStatistics 负责。 */
    void tick(long duration) {
        if (!closed) {
            ticks.tick(duration, nanoTime.getAsLong());
        }
    }

    /**
     * 同步应用完整世界列表和在线玩家列表；元素必须非空且本身不可变。
     * 世界按命名空间和名称归并，缺席世界立即删除其指标；玩家按 UUID 归并，
     * 缺席玩家先置为离线。调用方需保证列表在复制期间不被并发修改。
     */
    synchronized void update(List<WorldSnapshot> worldSnapshots, List<PlayerSnapshot> playerSnapshots) {
        if (closed) {
            return;
        }
        // 在改变注册表成员之前复制并检查列表，避免保留调用方的可变集合，
        // 也避免后续才遇到空元素时已经应用了一部分更新；这不保证其他异常下的事务回滚。
        List<WorldSnapshot> nextWorlds = new ArrayList<>(worldSnapshots);
        List<PlayerSnapshot> nextPlayers = new ArrayList<>(playerSnapshots);
        nextWorlds.forEach(value -> Objects.requireNonNull(value, "world"));
        nextPlayers.forEach(value -> Objects.requireNonNull(value, "player"));
        Set<List<String>> seenWorlds = new HashSet<>();
        for (WorldSnapshot snapshot : nextWorlds) {
            List<String> key = Arrays.asList(snapshot.getNamespace(), snapshot.getName());
            seenWorlds.add(key);
            WorldMeters meters = worlds.get(key);
            if (meters == null) {
                meters = new WorldMeters(snapshot);
                worlds.put(key, meters);
            } else {
                meters.snapshot = snapshot;
            }
        }
        Iterator<Map.Entry<List<String>, WorldMeters>> worldIterator = worlds.entrySet().iterator();
        while (worldIterator.hasNext()) {
            Map.Entry<List<String>, WorldMeters> entry = worldIterator.next();
            if (!seenWorlds.contains(entry.getKey())) {
                entry.getValue().meters.forEach(registry::remove);
                worldIterator.remove();
            }
        }
        if (enabled("playerOnline")) {
            long now = nanoTime.getAsLong();
            expirePlayers(now);
            Set<UUID> online = new HashSet<>();
            for (PlayerSnapshot snapshot : nextPlayers) {
                online.add(snapshot.getId());
                markPlayerOnline(snapshot);
            }
            players.forEach((id, meter) -> {
                if (!online.contains(id)) {
                    markPlayerOffline(meter, now);
                }
            });
        }
    }

    /** 处理即时加入事件，避免短于周期采样间隔的玩家会话完全漏记。 */
    synchronized void playerJoined(PlayerSnapshot snapshot) {
        if (closed || !enabled("playerOnline")) {
            return;
        }
        Objects.requireNonNull(snapshot, "player");
        expirePlayers(nanoTime.getAsLong());
        markPlayerOnline(snapshot);
    }

    /** 处理即时离线事件；未知 UUID 不创建指标，已有离线记录不重新计时。 */
    synchronized void playerLeft(UUID id) {
        if (closed || !enabled("playerOnline")) {
            return;
        }
        Objects.requireNonNull(id, "id");
        long now = nanoTime.getAsLong();
        expirePlayers(now);
        PlayerMeter meter = players.get(id);
        if (meter != null) {
            markPlayerOffline(meter, now);
        }
    }

    /** 调用方持有实例锁；改名时必须删除旧 Gauge，因为标签属于指标身份，不能原地改名。 */
    private void markPlayerOnline(PlayerSnapshot snapshot) {
        PlayerMeter meter = players.get(snapshot.getId());
        if (meter != null && !meter.name.equals(snapshot.getName())) {
            registry.remove(meter.gauge);
            players.remove(snapshot.getId());
            meter = null;
        }
        if (meter == null) {
            meter = new PlayerMeter(snapshot);
            players.put(snapshot.getId(), meter);
        }
        meter.online = true;
    }

    /** 只在在线转离线的边沿记录纳秒时间，重复快照或离线事件不会延长五分钟保留期。 */
    private void markPlayerOffline(PlayerMeter meter, long now) {
        if (meter.online) {
            meter.offlineSince = now;
            meter.online = false;
        }
    }

    /**
     * 按单调纳秒时间惰性清理：更新、玩家事件和抓取都会触发，没有后台定时清理线程。
     * 恰好达到五分钟即删除离线序列；在线记录不因存续时间过长而过期。
     * 单独加锁使抓取线程可安全调用，已持锁的更新路径依赖 Java 监视器的可重入性。
     */
    private synchronized void expirePlayers(long now) {
        Iterator<PlayerMeter> iterator = players.values().iterator();
        while (iterator.hasNext()) {
            PlayerMeter meter = iterator.next();
            if (!meter.online && now - meter.offlineSince >= OFFLINE_RETENTION) {
                registry.remove(meter.gauge);
                iterator.remove();
            }
        }
    }

    /**
     * 先清理到期玩家，再生成 Prometheus 文本；关闭后新进入的调用返回空文本。
     * 关闭检查与实际抓取并非一个原子操作，在途抓取可能与关闭或快照更新交错。
     */
    String scrape() {
        if (closed) {
            return "";
        }
        expirePlayers(nanoTime.getAsLong());
        // 遍历世界目录或读取 JVM 管理 Bean 时不持有本对象的锁，避免慢 I/O 阻塞
        // 服务端更新。代价是整份抓取不是原子快照，各 Gauge 可以看到不同更新时刻。
        return registry.scrape();
    }

    /**
     * 幂等关闭本轮状态，先发布关闭标记，再逐一清理绑定器（包括 GC 通知监听）和注册表。
     * 单个绑定器失败不阻止其余绑定器清理；最后释放世界及玩家的强引用。
     * 本方法不等待已越过关闭检查的抓取或 tick 完成。
     */
    @Override
    public synchronized void close() throws Exception {
        if (closed) {
            return;
        }
        closed = true;
        Exception failure = null;
        for (AutoCloseable binder : binders) {
            try {
                binder.close();
            } catch (Exception e) {
                if (failure == null) { failure = e; } else { failure.addSuppressed(e); }
            }
        }
        binders.clear();
        try {
            registry.close();
        } finally {
            worlds.clear();
            players.clear();
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** 同一世界的一组 Gauge，持有当前快照和已注册指标，便于世界消失时统一移除。 */
    private final class WorldMeters {
        // 用一次 volatile 引用替换发布完整的不可变快照，HTTP 线程无需读取活动游戏对象。
        private volatile WorldSnapshot snapshot;
        private final List<Meter> meters = new ArrayList<>();

        WorldMeters(WorldSnapshot snapshot) {
            this.snapshot = snapshot;
            add("entities", "entities", value -> value.snapshot.getEntities());
            add("loadedChunks", "loaded.chunks", value -> value.snapshot.getLoadedChunks());
            add("playersWorld", "players.world", value -> value.snapshot.getPlayers());
            add("worldSize", "world.size", value -> worldSize(value.snapshot.getPath()));
        }

        private void add(String key, String name, ToDoubleFunction<WorldMeters> value) {
            if (enabled(key)) {
                meters.add(Gauge.builder(name, this, value)
                        .tag("world", snapshot.getName()).tag("mod", snapshot.getNamespace())
                        .register(registry));
            }
        }
    }

    /** UUID 对应的玩家指标；外层映射保留强引用，使离线期间 Gauge 仍可稳定导出 0。 */
    private final class PlayerMeter {
        private final String name;
        private final Gauge gauge;
        // Gauge 在外层实例锁之外求值，因此在线标记必须跨线程可见。
        private volatile boolean online = true;
        // 仅在外层实例锁内读写；只在 online 为 false 时用于过期判断，无需 volatile。
        private long offlineSince;

        PlayerMeter(PlayerSnapshot snapshot) {
            name = snapshot.getName();
            gauge = Gauge.builder("player.online", this, value -> value.online ? 1 : 0)
                    .description("Online state by player name")
                    .tag("name", name).tag("uid", snapshot.getId().toString()).register(registry);
        }
    }

    /**
     * 在抓取线程递归累加目录中文件的逻辑大小，返回字节数，不缓存也不计算磁盘分配块数。
     * 默认不跟随符号链接；单个访问失败的条目跳过，因此结果可能只是可访问部分的总量。
     * 遍历抛出 I/O 或安全异常时返回 NaN，而不是把失败伪装成空目录；此处没有耗时上限，
     * 并且目录可在遍历期间变化，返回值不是文件系统的原子快照。
     */
    private static double worldSize(Path path) {
        final long[] size = {0};
        try {
            Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    size[0] += attributes.size();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException failure) {
                    return FileVisitResult.CONTINUE;
                }
            });
            return size[0];
        } catch (IOException | SecurityException failure) {
            return Double.NaN;
        }
    }
}
