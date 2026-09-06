package live.noumifuurinn;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * NeoForge 1.20.5 起的共用入口，使用注入的 ModContainer 注册配置。
 * 所列 20.5/20.6、21.0～21.11 及 26.1～26.2 pin 均保留此处使用的事件和构造注入接口。
 * 此系列将服务端 tick 拆为 ServerTickEvent.Pre/Post，不再检查旧版 TickEvent 的 phase。
 * FML 11 仍以 IEventBus.addListener 注册监听，ModConfigEvent.Reloading 仍走模组总线。
 * 入口仅适配加载器事件；从 1.21.11 起的维度 identifier API 差异留在 WorldIdentity 源码变体中。
 * 配置事件走模组总线，游戏事件走 NeoForge 全局总线；重载由监控器切回服务器线程执行。
 */
@Mod(ForgeExporter.MODID)
public final class ForgeExporter {
    public static final String MODID = "forgeexporter";
    private final ServerMonitor monitor = new ServerMonitor(Config::snapshot);

    /** 使用当前容器注册 COMMON 配置，绑定监听器但不在模组构造期间启动网络端点。 */
    public ForgeExporter(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        modBus.addListener(this::onReload);
        NeoForge.EVENT_BUS.addListener(this::onStarted);
        NeoForge.EVENT_BUS.addListener(this::onStopping);
        NeoForge.EVENT_BUS.addListener(this::beforeTick);
        NeoForge.EVENT_BUS.addListener(this::afterTick);
        NeoForge.EVENT_BUS.addListener(this::onPlayerJoined);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLeft);
    }

    /** 服务器启动完成后创建运行时，并在服务器线程读取初始世界及玩家列表。 */
    private void onStarted(ServerStartedEvent event) {
        monitor.start(event.getServer());
    }

    /** 在停服生命周期内撤销服务器引用并关闭监控资源。 */
    private void onStopping(ServerStoppingEvent event) {
        monitor.stop();
    }

    /** Pre 事件确定本次 tick 的单调时钟起点，与同一服务器线程上的 Post 配对。 */
    private void beforeTick(ServerTickEvent.Pre event) {
        monitor.beforeTick();
    }

    /** Post 提交本次执行耗时，并由共享监控器决定是否刷新周期快照。 */
    private void afterTick(ServerTickEvent.Post event) {
        monitor.afterTick();
    }

    /** 即时身份快照补足周期采样间的短会话，不把玩家实体传入核心层。 */
    private void onPlayerJoined(PlayerEvent.PlayerLoggedInEvent event) {
        monitor.playerJoined(event.getEntity().getUUID(), event.getEntity().getName().getString());
    }

    /** 立即提交 UUID 对应的离线状态，序列保留与过期交由核心层处理。 */
    private void onPlayerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        monitor.playerLeft(event.getEntity().getUUID());
    }

    /** 过滤其他模组的重载通知；本回调不直接读取世界，也不在配置线程启停端点。 */
    private void onReload(ModConfigEvent.Reloading event) {
        if (MODID.equals(event.getConfig().getModId())) {
            monitor.reload();
        }
    }
}
