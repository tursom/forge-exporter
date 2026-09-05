package live.noumifuurinn;

import org.apache.commons.lang3.tuple.Pair;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.fml.event.server.FMLServerStartedEvent;
import net.minecraftforge.fml.event.server.FMLServerStoppingEvent;
import net.minecraftforge.fml.ExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.network.FMLNetworkConstants;

/**
 * Forge 1.16.5 的 Java 8 入口，隔离旧加载器 API，复用与新版相同的 ServerMonitor。
 * 此版本使用 fml.event.server 下的 FML 生命周期事件、ModConfig.Reloading 和 getPlayer，
 * 不可直接替换为新版 Forge 的 ServerStartedEvent、ModConfigEvent 或 getEntity。
 * 配置监听注册到模组总线，游戏事件注册到全局总线；世界访问保持在服务器线程。
 */
@Mod(ForgeExporter.MODID)
public final class ForgeExporter {
    public static final String MODID = "forgeexporter";
    private final ServerMonitor monitor = new ServerMonitor(Config::snapshot);

    /** 注册配置和事件桥接，等待服务器启动事件再创建监控资源。 */
    public ForgeExporter() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        // 旧 Forge 通过 DISPLAYTEST 扩展点声明服务端专用兼容性，允许远端未安装本模组。
        ModLoadingContext.get().registerExtensionPoint(ExtensionPoint.DISPLAYTEST,
                () -> Pair.of(() -> FMLNetworkConstants.IGNORESERVERONLY, (remote, isServer) -> true));
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::onReload);
        MinecraftForge.EVENT_BUS.addListener(this::onStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onTick);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerJoined);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLeft);
    }

    /** 使用旧版启动完成事件提供的服务器实例，立即建立初始快照。 */
    private void onStarted(FMLServerStartedEvent event) {
        monitor.start(event.getServer());
    }

    /** 在旧版停止事件中清理端点及采集状态，并撤销重载所需的服务器引用。 */
    private void onStopping(FMLServerStoppingEvent event) {
        monitor.stop();
    }

    /** START/END 在服务器线程配对计时，周期快照刷新频率由共享监控器累计 tick 决定。 */
    private void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            monitor.beforeTick();
        } else {
            monitor.afterTick();
        }
    }

    /** 旧事件通过 getPlayer 提供玩家；立即复制身份，保留快照间隔内的短会话。 */
    private void onPlayerJoined(PlayerEvent.PlayerLoggedInEvent event) {
        monitor.playerJoined(event.getPlayer().getUUID(), event.getPlayer().getName().getString());
    }

    /** 离线只需 UUID，具体指标置零和保留策略不依赖旧版玩家实体类型。 */
    private void onPlayerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        monitor.playerLeft(event.getPlayer().getUUID());
    }

    /** 旧版重载事件嵌套在 ModConfig 内；筛选模组后投递服务器线程，失败后仍可再次重载。 */
    private void onReload(ModConfig.Reloading event) {
        if (MODID.equals(event.getConfig().getModId())) {
            monitor.reload();
        }
    }
}
