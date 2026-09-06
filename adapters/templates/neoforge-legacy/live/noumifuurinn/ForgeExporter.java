package live.noumifuurinn;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * NeoForge 1.20.2～1.20.4 的过渡版入口：包名已迁移到 net.neoforged，但仍使用 ModLoadingContext
 * 注册配置，并以 TickEvent.ServerTickEvent 的阶段区分 tick 开始和结束。
 * 已核对 20.2.93、20.3.8-beta、20.4.251：均提供 ModConfigSpec，FML 1/2 均支持 IEventBus 注入。
 * 旧容器没有 registerConfig，不能因其支持容器注入就改用后续版本的容器配置 API。
 * 从 1.20.5 起改用 neoforge 入口的 ModContainer.registerConfig 和 Pre/Post 事件。
 * FML 1 的 mandatory 元数据另选 neoforge-early，避免与 FML 2 的 type 依赖声明混用。
 * 配置回调与游戏事件分属模组总线和 NeoForge 全局总线，监控器负责重载的服务器线程调度。
 */
@Mod(ForgeExporter.MODID)
public final class ForgeExporter {
    public static final String MODID = "forgeexporter";
    private final ServerMonitor monitor = new ServerMonitor(Config::snapshot);

    /** 使用加载器注入的模组总线监听配置；这里只连线，监控资源在服务器启动完成后创建。 */
    public ForgeExporter(IEventBus modBus) {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        modBus.addListener(this::onReload);
        NeoForge.EVENT_BUS.addListener(this::onStarted);
        NeoForge.EVENT_BUS.addListener(this::onStopping);
        NeoForge.EVENT_BUS.addListener(this::onTick);
        NeoForge.EVENT_BUS.addListener(this::onPlayerJoined);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLeft);
    }

    /** 在服务器线程建立运行时及首次全量快照。 */
    private void onStarted(ServerStartedEvent event) {
        monitor.start(event.getServer());
    }

    /** 随服务器停止释放采集与网络资源，阻止后续配置回调重新启动。 */
    private void onStopping(ServerStoppingEvent event) {
        monitor.stop();
    }

    /** 1.20.2～1.20.4 以 START/END 阶段配对计时；这里不能使用后续版本的 Pre/Post 事件。 */
    private void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            monitor.beforeTick();
        } else {
            monitor.afterTick();
        }
    }

    /** getEntity 已是该版玩家访问 API；立即提交脱离实体的身份快照，捕获短会话。 */
    private void onPlayerJoined(PlayerEvent.PlayerLoggedInEvent event) {
        monitor.playerJoined(event.getEntity().getUUID(), event.getEntity().getName().getString());
    }

    /** 按 UUID 标记离线，不等待下次全量玩家列表刷新。 */
    private void onPlayerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        monitor.playerLeft(event.getEntity().getUUID());
    }

    /** 仅接受本模组的配置变更，再由监控器在服务器线程关闭旧周期并读取新配置。 */
    private void onReload(ModConfigEvent.Reloading event) {
        if (MODID.equals(event.getConfig().getModId())) {
            monitor.reload();
        }
    }
}
