package live.noumifuurinn.exporter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 保存 prefix、tags、meters 和 prometheus 配置段的不可变值，供采集和传输模块共享。
 * 构造时防御性复制映射，并拒绝为 null 的键和值；字符串与布尔值本身不可变，
 * 因而外部修改原始映射不会改变运行时配置，读取配置也不需要额外加锁。
 */
public final class ExporterSettings {
    private final String prefix;
    private final Map<String, String> tags;
    private final Map<String, Boolean> meters;
    private final boolean prometheusEnabled;
    private final String host;
    private final int port;
    private final String unixSocketPath;
    private final boolean reuseMinecraftPort;

    /** 保留七参构造器兼容性，默认关闭 Minecraft 端口复用。 */
    public ExporterSettings(String prefix, Map<String, String> tags, Map<String, Boolean> meters,
                            boolean prometheusEnabled, String host, int port, String unixSocketPath) {
        this(prefix, tags, meters, prometheusEnabled, host, port, unixSocketPath, false);
    }

    /**
     * 创建一次生命周期及其后续重启共同使用的配置，不负责读取平台配置文件。
     *
     * @param prefix 指标名称前缀，原样拼接到 Micrometer 名称前，可为空字符串
     * @param tags 附加到全部指标的公共标签，保留输入映射的迭代顺序
     * @param meters 以驼峰配置键指定指标开关，省略的键默认启用
     * @param prometheusEnabled 是否启用传输端点，不影响直接调用运行时 scrape
     * @param host TCP 绑定主机名或地址，由传输层解析
     * @param port TCP 端口号，范围 0 至 65535；0 请求系统分配临时端口
     * @param unixSocketPath Unix socket 路径，空字符串表示未请求；非空时需要支持它的端点
     * @param reuseMinecraftPort 是否复用 Minecraft 绑定地址与端口；开启时不另开监听端口，host 和 port 不适用但仍校验
     * @throws NullPointerException 引用参数或映射中的键值为 null 时抛出
     * @throws IllegalArgumentException 端口超出范围，或端口复用与非空 Unix socket 路径互斥时抛出，即使端点已禁用
     */
    public ExporterSettings(String prefix, Map<String, String> tags, Map<String, Boolean> meters,
                            boolean prometheusEnabled, String host, int port, String unixSocketPath,
                            boolean reuseMinecraftPort) {
        this.prefix = Objects.requireNonNull(prefix, "prefix");
        this.tags = immutableCopy(tags);
        this.meters = immutableCopy(meters);
        this.prometheusEnabled = prometheusEnabled;
        this.host = Objects.requireNonNull(host, "host");
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port must be between 0 and 65535");
        }
        this.port = port;
        this.unixSocketPath = Objects.requireNonNull(unixSocketPath, "unixSocketPath");
        if (reuseMinecraftPort && !unixSocketPath.isEmpty()) {
            throw new IllegalArgumentException("prometheus.reuseMinecraftPort 与非空 prometheus.unixSocketPath 互斥，即使 prometheus.enabled 为 false 也不能同时配置");
        }
        this.reuseMinecraftPort = reuseMinecraftPort;
    }

    /** 复制而非仅包装原映射，防止调用方持有的可变引用绕过只读视图。 */
    private static <T> Map<String, T> immutableCopy(Map<String, T> source) {
        Map<String, T> result = new LinkedHashMap<>();
        Objects.requireNonNull(source, "map").forEach((key, value) ->
                result.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value")));
        return Collections.unmodifiableMap(result);
    }

    /** @return 原始名称前缀，不包含由 Prometheus 命名转换产生的变化 */
    public String getPrefix() { return prefix; }
    /** @return 不可修改的公共标签映射 */
    public Map<String, String> getTags() { return tags; }
    /** @return 显式配置的开关映射，不补入省略键的默认值 */
    public Map<String, Boolean> getMeters() { return meters; }
    /** @return 是否启用传输端点 */
    public boolean isPrometheusEnabled() { return prometheusEnabled; }
    /** @return TCP 绑定主机配置 */
    public String getHost() { return host; }
    /** @return 配置端口号；若为 0，实际端口需在端点启动后查询 */
    public int getPort() { return port; }
    /** @return Unix socket 路径配置，空字符串表示未请求此传输 */
    public String getUnixSocketPath() { return unixSocketPath; }
    /** @return 是否复用 Minecraft 绑定地址与端口，默认关闭 */
    public boolean isReuseMinecraftPort() { return reuseMinecraftPort; }

    /**
     * 查询 meters 中的驼峰配置键；省略或未知的键均按默认值 true 处理。
     *
     * @param key 指标配置键，不是最终导出的 Prometheus 指标名称
     * @return 显式开关值，或未配置时的 true
     */
    public boolean isMeterEnabled(String key) {
        return meters.getOrDefault(key, Boolean.TRUE);
    }
}
