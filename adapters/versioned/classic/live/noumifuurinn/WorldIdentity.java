package live.noumifuurinn;

import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * 当前矩阵中 Forge 1.18.2 至 1.20.1、NeoForge 1.20.4/1.21.1/1.21.8 使用的世界标识实现。
 * 相比 1.16.5，映射改用 ServerLevel、LevelResource，维度目录 API 直接接收并返回 Path；
 * 资源键仍使用 location，与 1.21.11 的 identifier 变体分开选择。
 * 仅在服务器线程提取快照所需身份与目录，不持有世界引用，也不负责磁盘大小统计。
 */
final class WorldIdentity {
    private WorldIdentity() {}

    /** 使用游戏自身的维度存储规则解析目录，兼容主世界、原版其他维度及自定义维度。 */
    static Path path(MinecraftServer server, ServerLevel world) {
        return DimensionType.getStorageFolder(world.dimension(), server.getWorldPath(LevelResource.ROOT));
    }

    /** 命名空间独立作为标签，使相同路径但不同命名空间的维度保持区分。 */
    static String namespace(ServerLevel world) {
        return world.dimension().location().getNamespace();
    }

    /** 提取资源标识路径作为维度名称标签，不使用本地化显示名或文件名。 */
    static String name(ServerLevel world) {
        return world.dimension().location().getPath();
    }
}
