package live.noumifuurinn.exporter;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * 与游戏版本无关的监控入口，拥有一组可关闭、可重新启动的采集状态和传输端点。
 * 适配层应在服务端线程提交 tick、世界快照及玩家事件；HTTP 线程只读取采集状态，
 * 不直接访问游戏对象。每次重新启动都会创建新的注册表、统计窗口和玩家记录。
 */
public final class ExporterRuntime implements AutoCloseable {
    private final ExporterSettings settings;
    private final MetricsEndpoint endpoint;
    private final LongSupplier nanoTime;
    // start/close 用实例锁串行化生命周期；volatile 将已初始化的状态发布给无锁入口。
    // 每个入口只读取一次引用，因此与关闭竞争的调用仍可能进入旧状态，由旧状态检查关闭标记。
    private volatile MonitoringState state;

    /**
     * 创建使用 Java 8 TCP HTTP 端点和系统单调时钟的运行时；构造时不启动采集或监听端口。
     * @param settings 不可为 null 的不可变配置
     */
    public ExporterRuntime(ExporterSettings settings) {
        this(settings, new HttpMetricsEndpoint());
    }

    /**
     * 使用指定的不可变配置及传输端点，时间来源为 System.nanoTime。
     * 端点由本运行时管理；关闭 HTTP 时不会调用端点的启动或关闭方法。
     * @param settings 不可为 null 的不可变配置
     * @param endpoint 不可为 null、支持关闭后重启的传输端点
     */
    public ExporterRuntime(ExporterSettings settings, MetricsEndpoint endpoint) {
        this(settings, endpoint, System::nanoTime);
    }

    /**
     * 注入配置、传输和时钟，便于适配可选传输并确定性地测试时间边界。
     *
     * @param settings 非空的不可变配置，在所有重启周期中复用
     * @param endpoint 非空的端点，必须支持关闭后再次启动
     * @param nanoTime 非空时钟，返回单调不回退的纳秒时间；只计算时间差，不使用日历时间
     */
    public ExporterRuntime(ExporterSettings settings, MetricsEndpoint endpoint, LongSupplier nanoTime) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /**
     * 启动新的采集周期；已经启动时不重复注册指标或打开端点。
     * 先准备采集状态和端点，全部成功后才发布状态。失败时尝试清理已分配资源，
     * 将清理异常附加到原始异常，保留后续重试启动的能力。
     *
     * @throws Exception 初始化采集或启动传输失败时抛出
     */
    public synchronized void start() throws Exception {
        if (state != null) {
            return;
        }
        MonitoringState next = new MonitoringState(settings, nanoTime);
        try {
            next.start();
            if (settings.isPrometheusEnabled()) {
                endpoint.start(settings, next::scrape);
            }
            state = next;
        } catch (Exception | Error failure) {
            if (settings.isPrometheusEnabled()) {
                try {
                    endpoint.close();
                } catch (Exception cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
            }
            try {
                next.close();
            } catch (Exception cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * 在每个服务端 tick 结束时提交该 tick 的耗时；TPS 另由注入时钟的实际经过时间计算。
     * 未启动或已关闭时忽略合法样本，但负值检查始终执行。
     *
     * @param durationNanos 本次 tick 耗时，单位纳秒，必须非负
     */
    public void tick(long durationNanos) {
        if (durationNanos < 0) {
            throw new IllegalArgumentException("durationNanos must be nonnegative");
        }
        MonitoringState current = state;
        if (current != null) {
            current.tick(durationNanos);
        }
    }

    /**
     * 用完整列表替换当前世界及在线玩家集合，适配层应在启动时及此后周期性调用。
     * 本项目适配层每 20 个服务端 tick 更新一次，低 TPS 时不等于固定现实一秒。
     * 活跃周期内会复制列表并检查元素不为 null；调用方不得在复制过程中并发修改列表。
     * 未出现在列表中的世界会移除，缺席玩家则转为离线并进入保留期；非活跃周期忽略调用。
     *
     * @param worlds 当前全部世界的不可变快照，允许空列表，但列表和元素不得为 null
     * @param players 当前全部在线玩家的不可变快照，允许空列表，但列表和元素不得为 null
     */
    public void update(List<WorldSnapshot> worlds, List<PlayerSnapshot> players) {
        MonitoringState current = state;
        if (current != null) {
            current.update(worlds, players);
        }
    }

    /**
     * 立即标记玩家在线，捕获两次周期快照之间发生的短会话。
     * 非活跃周期或玩家指标关闭时忽略；同一 UUID 改名会替换旧标签对应的序列。
     *
     * @param player 非空玩家快照，以 UUID 标识玩家，以名称作为展示标签
     */
    public void playerJoined(PlayerSnapshot player) {
        MonitoringState current = state;
        if (current != null) {
            current.playerJoined(player);
        }
    }

    /**
     * 将已知玩家标为离线，序列以值 0 保留至本次断线满五分钟。
     * 重复离线事件不延长保留期；未知玩家、非活跃周期或指标关闭时不创建记录。
     *
     * @param id 离线玩家的非空 UUID
     */
    public void playerLeft(UUID id) {
        MonitoringState current = state;
        if (current != null) {
            current.playerLeft(id);
        }
    }

    /**
     * 返回 Prometheus 0.0.4 文本，即使 HTTP 关闭也可直接调用。
     * 未启动或已关闭时返回空文本；采集可能读取 JVM 数据及遍历世界目录，
     * 各指标独立求值，不保证整份结果对应同一个瞬间。
     * @return 当前采集文本；非活跃周期返回空字符串
     */
    public String scrape() {
        MonitoringState current = state;
        return current == null ? "" : current.scrape();
    }

    /**
     * 幂等地结束当前周期，先撤下公开状态，再关闭端点及采集资源；之后可以重新启动。
     * 端点关闭失败仍会清理采集状态，并保留多个清理异常；已经取得旧引用的在途调用
     * 不会因此被强制等待或取消。
     *
     * @throws Exception 端点或采集资源清理失败时抛出
     */
    @Override
    public synchronized void close() throws Exception {
        MonitoringState previous = state;
        if (previous == null) {
            return;
        }
        state = null;
        Exception failure = null;
        try {
            if (settings.isPrometheusEnabled()) {
                endpoint.close();
            }
        } catch (Exception e) {
            failure = e;
        } finally {
            try {
                previous.close();
            } catch (Exception e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
