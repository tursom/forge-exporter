package live.noumifuurinn;

import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Minecraft 1.17.1 已采用 Mojang 类名，但维度目录帮助方法仍返回 File。
 * 在适配层转成核心使用的 Path，避免把旧版文件类型差异传播到采集与 HTTP 模块。
 */
final class WorldIdentity {
    private WorldIdentity() {}

    /** 仅使用公开目录 API，不依赖服务器存储字段或访问转换器。 */
    static Path path(MinecraftServer server, ServerLevel world) {
        return DimensionType.getStorageFolder(world.dimension(), server.getWorldPath(LevelResource.ROOT).toFile())
                .toPath();
    }

    /** @return 维度命名空间，对应指标的 mod 标签 */
    static String namespace(ServerLevel world) {
        return world.dimension().location().getNamespace();
    }

    /** @return 维度标识的路径部分，对应指标的 world 标签 */
    static String name(ServerLevel world) {
        return world.dimension().location().getPath();
    }
}
