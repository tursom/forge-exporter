package live.noumifuurinn;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import live.noumifuurinn.exporter.ExporterSettings;
import ${specImport};

/**
 * 跨加载器配置定义模板，将加载器的可变配置值转换为核心层的不可变 ExporterSettings。
 * 构建时以 specImport 和 specType 选择 ForgeConfigSpec 或 NeoForge 的 ModConfigSpec，
 * 其余配置键、默认值和验证规则保持一致；模板自身不是直接参与编译的最终源码。
 * SPEC 在模组构造阶段注册为 COMMON 配置；读取与快照转换由 ServerMonitor 在服务器线程发起。
 */
public final class Config {
    private static final ${specType}.Builder BUILDER = new ${specType}.Builder();
    private static final ${specType}.ConfigValue<String> PREFIX = BUILDER
            .comment("指标名称前缀，默认 mc.；先拼接到指标名，再由 Prometheus 命名规则转换，空字符串表示不添加前缀").define("prefix", "mc.");
    private static final ${specType}.ConfigValue<UnmodifiableConfig> TAGS = BUILDER
            .comment("附加到全部指标的公共标签，键为标签名、值必须为字符串；默认空表，可用于区分服务器或部署环境")
            .define("tags", () -> com.electronwill.nightconfig.core.Config.of(TomlFormat.instance()),
                    Config::validTags);
    private static final ${specType}.BooleanValue ENABLED;
    private static final ${specType}.BooleanValue REUSE_MINECRAFT_PORT;
    private static final ${specType}.ConfigValue<String> HOST;
    private static final ${specType}.IntValue PORT;
    private static final ${specType}.ConfigValue<String> UNIX_SOCKET_PATH;
    private static final Map<String, ${specType}.BooleanValue> METERS = new LinkedHashMap<>();
    public static final ${specType} SPEC;

    static {
        // 此分组控制 HTTP 暴露，不关闭核心采集；host 默认监听所有 IPv4 接口，部署时应配合访问控制。
        // 配置文件端口限定 1 至 65535，默认 9225；核心设置允许的临时端口 0 不对该配置入口开放。
        // 未复用时，unixSocketPath 为空表示 TCP；非空时由所选传输决定支持情况，Java 17+ 的 Jetty 优先使用 Unix。
        BUILDER.push("prometheus");
        ENABLED = BUILDER.define("enabled", true);
        REUSE_MINECRAFT_PORT = BUILDER
                .comment("默认关闭；开启后复用本后端 Minecraft 服务端的绑定地址与端口，不额外监听 9225 或其他独立端口",
                        "指标接口不鉴权；沿用 Minecraft 绑定地址，请通过网络访问控制限制访问",
                        "开启时既有 host 和 port 配置不适用、将被忽略，但仍保留值校验",
                        "与非空 unixSocketPath 互斥，即使 enabled 为 false 也拒绝冲突配置")
                .define("reuseMinecraftPort", false);
        HOST = BUILDER.define("host", "0.0.0.0");
        PORT = BUILDER.defineInRange("port", 9225, 1, 65535);
        UNIX_SOCKET_PATH = BUILDER.define("unixSocketPath", "");
        BUILDER.pop();
        // 键名属于稳定配置接口，不是 Prometheus 最终导出的名称；各指标默认开启。
        BUILDER.push("meters");
        for (String key : new String[] {"processor", "gc", "entities", "loadedChunks", "memory",
                "playerOnline", "playersWorld", "threads", "tickDurationAverage", "tickDurationMax",
                "tickDurationMedian", "tickDurationMin", "tps", "worldSize"}) {
            METERS.put(key, BUILDER.define(key, true));
        }
        BUILDER.pop();
        SPEC = BUILDER.build();
    }

    private Config() {}

    /**
     * NightConfig 以配置表承载 tags，只允许表内每个值为字符串；空表合法。
     * 数字、布尔值及嵌套表均被拒绝，使 snapshot 中的字符串转换建立在同一验证约定上。
     */
    private static boolean validTags(Object value) {
        if (!(value instanceof UnmodifiableConfig)) {
            return false;
        }
        for (Object tag : ((UnmodifiableConfig) value).valueMap().values()) {
            if (!(tag instanceof String)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 读取当前配置并复制标签与开关，避免运行时或 HTTP 线程保留加载器的可变配置对象。
     * 所有字段作为一次启动的配置使用，后续重载通过关闭旧运行时并重新取快照生效。
     * 读取、类型或设置验证错误向上抛出，由 ServerMonitor 处理本次启动失败及后续重载恢复。
     */
    public static ExporterSettings snapshot() {
        Map<String, String> tags = new LinkedHashMap<>();
        TAGS.get().valueMap().forEach((key, value) -> tags.put(key, (String) value));
        Map<String, Boolean> meters = new LinkedHashMap<>();
        METERS.forEach((key, value) -> meters.put(key, value.get()));
        return new ExporterSettings(PREFIX.get(), tags, meters, ENABLED.get(), HOST.get(), PORT.get(),
                UNIX_SOCKET_PATH.get(), REUSE_MINECRAFT_PORT.get());
    }
}
