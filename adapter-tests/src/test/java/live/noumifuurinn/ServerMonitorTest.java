package live.noumifuurinn;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import live.noumifuurinn.exporter.ExporterSettings;
import net.minecraft.server.MinecraftServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * 不启动 Minecraft/加载器的适配层回归测试，直接运行生产 ServerMonitor 与真实核心运行时。
 * 使用同包名的采样和传输替身，以及最小 MinecraftServer 替身，隔离游戏类、端口及系统指标副作用。
 * 重点验证失败后重载恢复和玩家事件桥接；调度替身同步执行任务，不证明真实线程调度或并发正确性。
 */
public class ServerMonitorTest {
    private ServerMonitor monitor;
    private final MinecraftServer server = new MinecraftServer();

    /** 关闭 JVM 绑定器及目录扫描，保留玩家/tick 等被测逻辑；网络启用但由替身接管，不真实监听。 */
    private static ExporterSettings settings() {
        Map<String, Boolean> meters = new HashMap<>();
        for (String key : new String[] {"gc", "memory", "threads", "processor", "worldSize"}) {
            meters.put(key, false);
        }
        return new ExporterSettings("mc.", Collections.emptyMap(), meters, true, "localhost", 9225, "");
    }

    /** 重置跨测试共享的传输开关与最后端点，避免上个用例的故障注入影响下个用例。 */
    @Before public void resetTransport() {
        MetricsTransport.failStart = false;
        MetricsTransport.last = null;
        MetricsTransport.selectedServer = null;
        MetricsTransport.selectedSettings = null;
    }

    /** 即使断言失败也关闭已创建的运行时，不让指标状态跨用例存活。 */
    @After public void stop() {
        if (monitor != null) {
            monitor.stop();
        }
    }

    /**
     * 注入首次端口绑定失败，验证失败后仍保留服务器引用，修正条件后可经重载成功启动。
     * submissions 同时检查重载走服务器调度入口；显式停服后再重载不应继续投递或复活端点。
     */
    @Test public void failedInitialBindCanRecoverByReloadWithoutRestartingMinecraft() {
        monitor = new ServerMonitor(ServerMonitorTest::settings);
        MetricsTransport.failStart = true;
        monitor.start(server);
        assertFalse(MetricsTransport.last.started);
        MetricsTransport.failStart = false;
        monitor.reload();
        assertTrue(MetricsTransport.last.started);
        assertEquals(1, server.submissions);
        monitor.stop();
        monitor.reload();
        assertEquals(1, server.submissions);
        assertFalse(MetricsTransport.last.started);
    }

    /**
     * 让配置供应者在重载时抛错，覆盖“旧运行时已关闭、新运行时尚未创建”的中间失败状态。
     * 再次有效重载应创建不同端点，证明恢复不是复用已关闭的旧实例，也不是无效配置回退。
     */
    @Test public void invalidReloadClosesOldExporterAndNextReloadRecovers() {
        AtomicBoolean invalid = new AtomicBoolean();
        monitor = new ServerMonitor(() -> {
            if (invalid.get()) {
                throw new IllegalArgumentException("Invalid tags");
            }
            return settings();
        });
        monitor.start(server);
        MetricsTransport.Endpoint original = MetricsTransport.last;
        assertTrue(original.started);
        invalid.set(true);
        monitor.reload();
        assertFalse(original.started);
        invalid.set(false);
        monitor.reload();
        assertNotSame(original, MetricsTransport.last);
        assertTrue(MetricsTransport.last.started);
        assertEquals(2, server.submissions);
    }

    /** 配置重载将新传输模式与同一游戏服务器一起传入工厂，旧端点必须先关闭。 */
    @Test public void reloadSelectsMinecraftPortAndCanReturnToDedicatedPort() {
        AtomicBoolean reuse = new AtomicBoolean();
        monitor = new ServerMonitor(() -> {
            ExporterSettings base = settings();
            return new ExporterSettings(base.getPrefix(), base.getTags(), base.getMeters(),
                    true, base.getHost(), base.getPort(), "", reuse.get());
        });
        monitor.start(server);
        assertSame(server, MetricsTransport.selectedServer);
        assertFalse(MetricsTransport.selectedSettings.isReuseMinecraftPort());
        MetricsTransport.Endpoint dedicated = MetricsTransport.last;
        reuse.set(true);
        monitor.reload();
        assertFalse(dedicated.started);
        assertTrue(MetricsTransport.selectedSettings.isReuseMinecraftPort());
        assertTrue(MetricsTransport.last.started);
        MetricsTransport.Endpoint shared = MetricsTransport.last;
        reuse.set(false);
        monitor.reload();
        assertFalse(shared.started);
        assertFalse(MetricsTransport.selectedSettings.isReuseMinecraftPort());
        assertTrue(MetricsTransport.last.started);
    }

    /** 关闭 Prometheus 时仍可采集，但运行时不得启动任何传输端点。 */
    @Test public void disabledPrometheusDoesNotStartEndpointWhenReuseRequested() {
        ExporterSettings base = settings();
        monitor = new ServerMonitor(() -> new ExporterSettings(base.getPrefix(), base.getTags(),
                base.getMeters(), false, base.getHost(), base.getPort(), "", true));
        monitor.start(server);
        assertFalse(MetricsTransport.last.started);
        assertTrue(MetricsTransport.selectedSettings.isReuseMinecraftPort());
        assertFalse(MetricsTransport.selectedSettings.isPrometheusEnabled());
    }

    /**
     * 不推进任何 tick，在两次周期快照之间完成登录和离线，断言仍留下值为零的玩家序列。
     * 停服后发送登录事件并读取旧供应者，验证事件被忽略且旧采集状态已关闭，而非泄露玩家记录。
     */
    @Test public void shortPlayerSessionIsRecordedWithoutWaitingForPeriodicSnapshot() {
        monitor = new ServerMonitor(ServerMonitorTest::settings);
        monitor.start(server);
        UUID id = UUID.randomUUID();
        monitor.playerJoined(id, "Alex");
        monitor.playerLeft(id);
        String scrape = MetricsTransport.last.scrape.get();
        assertTrue(scrape.contains("mc_player_online{name=\"Alex\",uid=\"" + id + "\"} 0.0"));
        monitor.stop();
        monitor.playerJoined(id, "Alex");
        assertEquals("", MetricsTransport.last.scrape.get());
    }
}
