package live.noumifuurinn.exporter;

import java.util.Objects;
import java.util.UUID;

/**
 * 服务端线程提交的不可变玩家身份快照，只保存 UUID 和名称，不持有游戏玩家对象。
 * 在线状态和断线计时由采集状态另行维护；名称发生变化时需提交新的快照，
 * 同一 UUID 对应的旧名称指标会被替换，避免残留旧标签序列。
 */
public final class PlayerSnapshot {
    private final UUID id;
    private final String name;

    /**
     * @param id 非空的玩家稳定标识，用于合并周期快照与加入、离开事件
     * @param name 采样时玩家名称，不得为 null，作为指标标签而非身份主键；名称合法性由适配层保证
     */
    public PlayerSnapshot(UUID id, String name) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
    }

    /** @return 玩家 UUID，重连或改名后仍用此值关联玩家记录 */
    public UUID getId() { return id; }
    /** @return 采样时名称，不会跟随游戏对象的后续变化自动更新 */
    public String getName() { return name; }
}
