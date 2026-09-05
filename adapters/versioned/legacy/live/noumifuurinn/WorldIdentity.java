package live.noumifuurinn;

import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.DimensionType;
import net.minecraft.world.storage.FolderName;

/**
 * Forge 1.16.5 的世界标识辅助实现，由 sourceVariant 为 legacy 的目标选择。
 * 旧映射使用 ServerWorld、FolderName 以及接收/返回 File 的维度目录 API，
 * 在边界转换为核心层使用的 Path；维度标签仍通过资源键的 location 读取。
 * 方法由采样器在服务器线程调用，不缓存世界对象，也不创建或扫描目录。
 */
final class WorldIdentity {
    private WorldIdentity() {}

    /** 交给游戏计算主世界、原版其他维度和自定义维度的真实目录，避免自行拼接维度路径。 */
    static Path path(MinecraftServer server, ServerWorld world) {
        return DimensionType.getStorageFolder(world.dimension(), server.getWorldPath(FolderName.ROOT).toFile())
                .toPath();
    }

    /** 命名空间与路径分别成为指标标签，防止不同模组使用相同维度路径时混淆身份。 */
    static String namespace(ServerWorld world) {
        return world.dimension().location().getNamespace();
    }

    /** 返回资源标识的路径部分，不是显示名称或磁盘目录名。 */
    static String name(ServerWorld world) {
        return world.dimension().location().getPath();
    }
}
