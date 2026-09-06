package live.noumifuurinn;

import java.io.IOException;
import java.util.function.Supplier;
import live.noumifuurinn.exporter.ExporterSettings;
import live.noumifuurinn.exporter.MetricsEndpoint;
import net.minecraft.server.MinecraftServer;

/**
 * 适配层测试专用的传输工厂，替换按 Java 版本选取的 jdk/jetty 同名生产实现。
 * 不打开网络资源；通过共享故障开关注入启动失败，并保留最近创建的端点供断言生命周期和采集结果。
 * 静态状态由测试前置步骤重置，设计用于当前串行用例，不提供并行测试隔离或线程安全保证。
 */
final class MetricsTransport {
    static boolean failStart;
    static Endpoint last;
    static MinecraftServer selectedServer;
    static ExporterSettings selectedSettings;

    /** 每次返回新替身，使测试可以识别重载是否真正替换了旧端点。 */
    static MetricsEndpoint create(MinecraftServer server, ExporterSettings settings) {
        selectedServer = server;
        selectedSettings = settings;
        last = new Endpoint();
        return last;
    }

    /**
     * MetricsEndpoint 契约的最小测试实现，只记录启动状态与真实运行时提供的 scrape 回调。
     * 不属于任何游戏版本的 API；关闭后保留回调，便于验证旧运行时清理后不再返回旧指标。
     */
    static final class Endpoint implements MetricsEndpoint {
        boolean started;
        Supplier<String> scrape;

        /** 先保存回调再模拟绑定失败，覆盖运行时已建立采集状态但端点未启动的失败路径。 */
        public void start(ExporterSettings settings, Supplier<String> scrape) throws IOException {
            this.scrape = scrape;
            if (failStart) {
                throw new IOException("Port occupied");
            }
            started = true;
        }

        /** 幂等标记停止，不额外清除回调，以免替身掩盖核心状态未清理的缺陷。 */
        public void close() {
            started = false;
        }
    }
}
