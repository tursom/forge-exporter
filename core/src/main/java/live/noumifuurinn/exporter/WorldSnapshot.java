package live.noumifuurinn.exporter;

import java.nio.file.Path;
import java.util.Objects;

/**
 * 在服务端线程采集的不可变世界数据，不保留任何活动的游戏对象。
 * 数量字段固定为采样时的值；Path 只标识存档位置，不是目录内容的快照，
 * 世界大小会在抓取指标时读取磁盘，因此可以与这些数量属于不同采样时刻。
 */
public final class WorldSnapshot {
    private final String namespace;
    private final String name;
    private final int entities;
    private final int loadedChunks;
    private final int players;
    private final Path path;

    /**
     * 引用参数不得为 null；数量由适配层保证口径与有效性，本构造器不校验数值范围。
     *
     * @param namespace 世界标识的命名空间，与名称共同确定世界，导出为 mod 标签
     * @param name 世界标识的名称部分，导出为 world 标签
     * @param entities 采样时实体数量，单位为个
     * @param loadedChunks 采样时已加载区块数量，单位为个
     * @param players 采样时该世界内的玩家数量，单位为人
     * @param path 用于抓取时统计文件大小的目录路径，不得为 null
     */
    public WorldSnapshot(String namespace, String name, int entities, int loadedChunks, int players, Path path) {
        this.namespace = Objects.requireNonNull(namespace, "namespace");
        this.name = Objects.requireNonNull(name, "name");
        this.entities = entities;
        this.loadedChunks = loadedChunks;
        this.players = players;
        this.path = Objects.requireNonNull(path, "path");
    }

    /** @return 世界命名空间，与名称共同构成注册表中的世界键 */
    public String getNamespace() { return namespace; }
    /** @return 世界名称，不包含命名空间 */
    public String getName() { return name; }
    /** @return 快照中的实体数，不重新访问世界 */
    public int getEntities() { return entities; }
    /** @return 快照中的已加载区块数 */
    public int getLoadedChunks() { return loadedChunks; }
    /** @return 快照中的世界玩家数 */
    public int getPlayers() { return players; }
    /** @return 存档目录位置；后续磁盘变化不受快照不可变性约束 */
    public Path getPath() { return path; }
}
