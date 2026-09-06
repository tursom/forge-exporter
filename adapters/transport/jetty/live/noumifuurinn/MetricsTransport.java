package live.noumifuurinn;

import live.noumifuurinn.exporter.JettyMetricsEndpoint;
import live.noumifuurinn.exporter.MetricsEndpoint;
import live.noumifuurinn.exporter.ExporterSettings;
import net.minecraft.server.MinecraftServer;

/**
 * Java 17 及以上目标的传输工厂，用于 Forge 1.18 起及全部已列出的 NeoForge 目标。
 * 构建选择此目录而非同包同名的 jdk 变体，将 Jetty 依赖限制在支持其 Java 版本的产物中。
 * 默认独立端点由 Jetty 管理 TCP/Unix socket；显式复用时借用游戏 Netty 监听器。
 */
final class MetricsTransport {
    private MetricsTransport() {}

    /** 只创建未启动的独立端点，由 ExporterRuntime 管理后续启动、关闭及失败清理。 */
    static MetricsEndpoint create(MinecraftServer server, ExporterSettings settings) {
        // 禁用 HTTP 时不访问游戏监听器；仅显式开启复用才接入 Minecraft 的 Netty pipeline。
        if (settings.isPrometheusEnabled() && settings.isReuseMinecraftPort()) {
            return MinecraftPortAccess.create(server);
        }
        return new JettyMetricsEndpoint();
    }
}
