package live.noumifuurinn;

import live.noumifuurinn.exporter.HttpMetricsEndpoint;
import live.noumifuurinn.exporter.MetricsEndpoint;
import live.noumifuurinn.exporter.ExporterSettings;
import net.minecraft.server.MinecraftServer;

/**
 * Java 8/16 目标的传输工厂，用于 Forge 1.16.5/1.17.1，由构建选择 jdk 源码目录。
 * 与 Jetty 变体保持同包同名，使共享监控器无需运行时反射或依赖 Java 17 API。
 * 独立模式用 JDK TCP，复用模式借用游戏 Netty；两种模式均不支持 Unix socket。
 */
final class MetricsTransport {
    private MetricsTransport() {}

    /** 每个监控周期创建独立端点；此处不绑定端口，启停和失败清理由运行时负责。 */
    static MetricsEndpoint create(MinecraftServer server, ExporterSettings settings) {
        // 复用实现只使用 Java 8 API 和游戏自带 Netty，不会令旧目标依赖 Jetty。
        if (settings.isPrometheusEnabled() && settings.isReuseMinecraftPort()) {
            return MinecraftPortAccess.create(server);
        }
        return new HttpMetricsEndpoint();
    }
}
