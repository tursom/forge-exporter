package live.noumifuurinn;

import java.util.UUID;
import java.util.function.Supplier;
import live.noumifuurinn.exporter.ExporterRuntime;
import live.noumifuurinn.exporter.ExporterSettings;
import live.noumifuurinn.exporter.PlayerSnapshot;
import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 各 Forge/NeoForge 版本共用的服务端监控生命周期桥接，不直接依赖加载器事件类型。
 * 启停、tick、玩家事件及世界采样均由服务器线程调用；HTTP 只访问运行时中的脱离游戏对象的快照。
 * 配置重载可能从其他线程进入，因此仅将重启任务投递给服务器，不在配置回调线程遍历世界。
 * 除用于跨线程识别服务器的引用外，其余可变字段依赖上述线程约定，不提供通用并发访问保证。
 */
public final class ServerMonitor {
    private static final Logger LOGGER = LogManager.getLogger("ForgeExporter");
    private final Supplier<ExporterSettings> settings;
    // 重载线程读取此引用；停止时先置空，使尚未执行的旧服务器重载任务失效。
    private volatile MinecraftServer server;
    private ExporterRuntime runtime;
    private ExporterSettings activeSettings;
    private long tickStart;
    private int ticks;

    /** 保存配置快照工厂，延迟到启动或重载时读取加载器配置。 */
    public ServerMonitor(Supplier<ExporterSettings> settings) {
        this.settings = settings;
    }

    /**
     * 在服务器线程结束旧周期，再以新配置创建独立运行时，并立即发布第一份完整快照。
     * 配置读取、端口绑定或首次采样抛出 Exception 时记录错误并清理已创建的运行时。
     * 失败后仍保留服务器引用，允许修正配置后重载恢复；这里不捕获 Error。
     * 重载并非无缝切换：旧运行时已关闭，即使新配置无效也不会回退到旧配置。
     */
    public void start(MinecraftServer server) {
        stop();
        this.server = server;
        try {
            activeSettings = settings.get();
            runtime = new ExporterRuntime(activeSettings, MetricsTransport.create(server, activeSettings));
            runtime.start();
            update();
            LOGGER.info("Forge Exporter started");
        } catch (Exception exception) {
            LOGGER.error("Unable to start Forge Exporter", exception);
            closeExporter();
        }
    }

    /** 在 tick 开始事件记录单调时钟，测量服务端本次 tick 的执行耗时而非两次 tick 的间隔。 */
    public void beforeTick() {
        tickStart = System.nanoTime();
    }

    /**
     * 在 tick 结束事件提交一次非负耗时，清除起点以避免重复结束事件重复计样。
     * 每累计 20 个有效 tick 刷新世界和玩家全量快照；正常 TPS 下约一秒，卡顿时会更慢。
     * 尚未启动或没有对应开始事件时不计样，也不推进快照计数。
     */
    public void afterTick() {
        if (runtime == null || tickStart == 0) {
            return;
        }
        runtime.tick(Math.max(0, System.nanoTime() - tickStart));
        tickStart = 0;
        if (++ticks >= 20) {
            ticks = 0;
            update();
        }
    }

    /**
     * 将重启投递到捕获的服务器实例；执行时再次比较引用，避免停服或切换服务器后重启旧实例。
     * 该检查按服务器身份生效，不合并同一服务器上连续提交的多次重载。
     */
    public void reload() {
        MinecraftServer current = server;
        if (current != null) {
            current.execute(() -> {
                if (server == current) {
                    start(current);
                }
            });
        }
    }

    /** 登录时立即复制 UUID 和名称，捕获两次全量快照之间就已结束的短会话。 */
    public void playerJoined(UUID id, String name) {
        if (runtime != null) {
            runtime.playerJoined(new PlayerSnapshot(id, name));
        }
    }

    /** 离线事件只传递稳定身份；离线序列的保留与过期由核心运行时管理，停用期间忽略事件。 */
    public void playerLeft(UUID id) {
        if (runtime != null) {
            runtime.playerLeft(id);
        }
    }

    /** 停服时先撤销服务器引用，再清理采集状态，使后续配置重载不再提交任务。 */
    public void stop() {
        server = null;
        closeExporter();
    }

    /**
     * 清除 tick 窗口并尽力关闭运行时；关闭抛出 Exception 时记录警告，最终仍丢弃旧引用。
     * 不清空服务器引用，供启动失败路径使用；真正停服由 stop 额外清空该引用。
     */
    private void closeExporter() {
        tickStart = 0;
        ticks = 0;
        if (runtime != null) {
            try {
                runtime.close();
            } catch (Exception exception) {
                LOGGER.warn("Unable to stop Forge Exporter cleanly", exception);
            } finally {
                runtime = null;
            }
        }
    }

    /** 只在服务器线程调用版本化采样实现，沿用本次启动的配置快照。 */
    private void update() {
        MinecraftSnapshots.update(runtime, server, activeSettings);
    }
}
