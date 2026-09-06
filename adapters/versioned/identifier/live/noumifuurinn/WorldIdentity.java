package live.noumifuurinn;

import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * NeoForge 1.21.11 及 26.1～26.2 的世界标识辅助实现，由 identifier 源码变体提供。
 * 官方 1.21.9/1.21.10 映射仍为 location；改名分界是 1.21.11，不能提前选用本变体。
 * 资源键通过 identifier 而非旧版 location 取得标识；ServerLevel、LevelResource
 * 和基于 Path 的维度目录 API 仍沿用 classic 变体的形式，26 系列也无需自行拼接目录。
 * 采样器在服务器线程调用本类，将字符串与目录写入快照，不让核心层依赖版本化游戏 API。
 */
final class WorldIdentity {
    private WorldIdentity() {}

    /** 仍委托游戏的维度存储规则计算目录，标识访问器改名不影响目录布局的处理方式。 */
    static Path path(MinecraftServer server, ServerLevel world) {
        return DimensionType.getStorageFolder(world.dimension(), server.getWorldPath(LevelResource.ROOT));
    }

    /** 使用新访问器读取命名空间；与路径组合区分不同模组的维度。 */
    static String namespace(ServerLevel world) {
        return world.dimension().identifier().getNamespace();
    }

    /** 返回资源标识的路径部分，保持与旧版本相同的指标标签语义。 */
    static String name(ServerLevel world) {
        return world.dimension().identifier().getPath();
    }
}
