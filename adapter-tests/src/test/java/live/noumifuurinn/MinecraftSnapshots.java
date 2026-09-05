package live.noumifuurinn;

import java.util.Collections;
import live.noumifuurinn.exporter.ExporterRuntime;
import live.noumifuurinn.exporter.ExporterSettings;
import net.minecraft.server.MinecraftServer;

/**
 * 适配层测试专用的 MinecraftSnapshots 替身，以同包同名替代按版本生成的生产采样模板。
 * 不对应某个 Minecraft 版本，也不模拟世界 API；提交空快照以驱动真实运行时的初始化路径，
 * 将测试范围限制在 ServerMonitor 的生命周期和即时玩家事件，而非游戏状态遍历。
 */
final class MinecraftSnapshots {
    /** 每次采样都表示“没有世界、没有在线玩家”，不保存入参或构造任何游戏对象。 */
    static void update(ExporterRuntime runtime, MinecraftServer server, ExporterSettings settings) {
        runtime.update(Collections.emptyList(), Collections.emptyList());
    }
}
