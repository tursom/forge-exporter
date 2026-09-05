package live.noumifuurinn;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import live.noumifuurinn.exporter.ExporterRuntime;
import live.noumifuurinn.exporter.ExporterSettings;
import live.noumifuurinn.exporter.PlayerSnapshot;
import live.noumifuurinn.exporter.WorldSnapshot;
import net.minecraft.server.MinecraftServer;
import ${worldImport};
import ${playerImport};
import ${entityImport};

/**
 * 共享的游戏状态采样模板，由构建按目标版本替换世界、玩家和实体的导入及类型。
 * 1.16.5 使用 ServerWorld、ServerPlayerEntity 和旧 Entity 包，后续目标使用 ServerLevel、
 * ServerPlayer 和新 Entity 包；维度标识与存储路径的差异另交给 WorldIdentity。
 * 本类只能在服务器线程访问游戏集合，输出仅含数值、字符串、UUID 和路径的快照，
 * 不将世界、实体或玩家对象交给 HTTP 线程。模板注释中的参数名也仅作普通文字说明。
 */
final class MinecraftSnapshots {
    private MinecraftSnapshots() {}

    /**
     * 先在本地构造全部世界和在线玩家列表，再一次性交给运行时替换，避免逐世界发布半份列表。
     * 周期快照负责校正当前集合；即时登录/离线事件另行提交，补足快照间隔内的短玩家会话。
     * 采样异常直接向调用方传播，本方法不发布尚未构造完成的列表，也不自行调度重试。
     */
    static void update(ExporterRuntime runtime, MinecraftServer server, ExporterSettings settings) {
        List<WorldSnapshot> worlds = new ArrayList<>();
        for (${worldType} world : server.getAllLevels()) {
            int entities = 0;
            // 实体遍历成本随已加载实体数增长；关闭此指标时跳过遍历，快照中的零值不代表真实实体数。
            if (settings.isMeterEnabled("entities")) {
                for (Entity ignored : world.getAllEntities()) {
                    entities++;
                }
            }
            // 这里只记录维度目录，不扫描磁盘；目录大小指标由核心层根据路径计算。
            Path path = WorldIdentity.path(server, world);
            worlds.add(new WorldSnapshot(WorldIdentity.namespace(world), WorldIdentity.name(world),
                    entities, world.getChunkSource().getLoadedChunksCount(), world.players().size(), path));
        }
        // 以服务端全局玩家列表为准；世界内玩家数仅是各世界的计数，不能替代带身份的在线集合。
        List<PlayerSnapshot> players = new ArrayList<>();
        for (${playerType} player : server.getPlayerList().getPlayers()) {
            players.add(new PlayerSnapshot(player.getUUID(), player.getName().getString()));
        }
        runtime.update(worlds, players);
    }
}
