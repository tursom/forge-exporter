package live.noumifuurinn;

import live.noumifuurinn.exporter.JettyMetricsEndpoint;
import live.noumifuurinn.exporter.MetricsEndpoint;

/**
 * Java 17 及以上目标的传输工厂，当前用于 Forge 1.18.2 起及所有已列出的 NeoForge 目标。
 * 构建选择此目录而非同包同名的 jdk 变体，将 Jetty 依赖限制在支持其 Java 版本的产物中。
 * TCP/Unix socket 的选择、平台支持检查和监听资源所有权都交给 JettyMetricsEndpoint。
 */
final class MetricsTransport {
    private MetricsTransport() {}

    /** 只创建未启动的独立端点，由 ExporterRuntime 管理后续启动、关闭及失败清理。 */
    static MetricsEndpoint create() {
        return new JettyMetricsEndpoint();
    }
}
