package live.noumifuurinn.exporter;

import java.util.function.Supplier;

/**
 * 可注入的指标传输边界，可由可选模块提供 Java 17 Unix socket 等实现。
 * 实现必须支持关闭后重新启动，并能在关闭时释放启动过程中已分配的部分资源。
 * 端点归 ExporterRuntime 管理，仅在 prometheus.enabled 为 true 时参与生命周期。
 */
public interface MetricsEndpoint extends AutoCloseable {
    /**
     * 启动本轮传输，并使用本轮采集函数响应请求；重启后不可继续使用旧周期的回调。
     *
     * @param settings 不可变监听配置，端口单位为 TCP 端口号，0 表示请求临时端口
     * @param scrape 线程安全的采集函数，返回 Prometheus 0.0.4 文本，可能执行耗时 I/O
     * @throws Exception 绑定地址或初始化传输资源失败时抛出
     */
    void start(ExporterSettings settings, Supplier<String> scrape) throws Exception;

    /**
     * 释放监听和工作资源，包括未完全启动时持有的资源；实现应允许重复关闭。
     *
     * @throws Exception 资源清理失败时抛出，由运行时继续尝试清理采集状态
     */
    @Override
    void close() throws Exception;
}
