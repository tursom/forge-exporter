package live.noumifuurinn;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import ${lifecyclePackage}.${startedEvent};
import ${lifecyclePackage}.${stoppingEvent};
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Forge 1.18.2、1.19.2、1.20.1 的模组入口模板，只负责把加载器事件转发给共享监控器。
 * 构建以 lifecyclePackage、startedEvent、stoppingEvent 填入生命周期导入和类型；
 * playerAccessor 在 1.18.2 为 getPlayer，在 1.19.2/1.20.1 为 getEntity。
 * 配置事件属于模组事件总线，游戏生命周期、tick 和玩家事件属于 Forge 全局事件总线。
 * 游戏事件在服务器线程调用监控器，配置重载则由监控器投递回服务器线程。
 */
@Mod(ForgeExporter.MODID)
public final class ForgeExporter {
    public static final String MODID = "forgeexporter";
    private final ServerMonitor monitor = new ServerMonitor(Config::snapshot);

    /** 注册 COMMON 配置及各自总线上的监听器，此时不绑定 HTTP，也不读取尚未启动的世界。 */
    public ForgeExporter() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::onReload);
        MinecraftForge.EVENT_BUS.addListener(this::onStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onTick);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerJoined);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLeft);
    }

    /** 服务器启动完成后取得实例，创建运行时并采集已有世界和在线玩家。 */
    private void onStarted(${startedEvent} event) {
        monitor.start(event.getServer());
    }

    /** 在服务器停止阶段释放端点和指标，并禁止后续重载复活已停止的监控。 */
    private void onStopping(${stoppingEvent} event) {
        monitor.stop();
    }

    /** 这组 Forge API 通过同一事件的 START/END 阶段界定耗时，不使用 NeoForge 新版的 Pre/Post 类型。 */
    private void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            monitor.beforeTick();
        } else {
            monitor.afterTick();
        }
    }

    /** 立即复制登录身份，避免只靠周期快照漏掉短连接；不保留事件中的玩家实体。 */
    private void onPlayerJoined(PlayerEvent.PlayerLoggedInEvent event) {
        monitor.playerJoined(event.${playerAccessor}().getUUID(), event.${playerAccessor}().getName().getString());
    }

    /** 按 UUID 提交离线事件，离线指标的保留期由核心层负责。 */
    private void onPlayerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        monitor.playerLeft(event.${playerAccessor}().getUUID());
    }

    /** 仅处理本模组配置；回调不直接重启，由监控器在服务器线程重新读取整份配置。 */
    private void onReload(ModConfigEvent.Reloading event) {
        if (MODID.equals(event.getConfig().getModId())) {
            monitor.reload();
        }
    }
}
