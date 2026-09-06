# 新增 Forge 目标实际装服验证

> 中间记录：这是三个新增目标的首次装服结果。后续全部 12 个 Forge 目标的重新构建及装服证据见 [最终 Forge 验证](version-expansion-final-forge.md)。

## 结论与范围

2026-09-05 对当前 Forge Exporter **2.4.0** 的三个新增目标进行了官方 installer 安装及实际服务端运行验证，均为 `verified`。本记录绑定下列精确 JAR 字节，不将同版本号的其它构建视为已经验证。

| 目标 | 实际 Forge Loader | 实际 Java | Done | 强制 GC pause count | 配置重载 off/on | 服务端退出 / 双端口关闭 |
| --- | --- | --- | --- | --- | --- | --- |
| forge-1.17.1 | 37.1.1 | Temurin 16.0.2+7 | 19.245s | 0 -> 1 | 通过 / 通过 | 0 / 通过 |
| forge-1.18 | 38.0.17 | Arch Linux OpenJDK 17.0.20.1+1 | 33.429s | 0 -> 1 | 通过 / 通过 | 0 / 通过 |
| forge-1.18.1 | 39.1.2 | Arch Linux OpenJDK 17.0.20.1+1 | 19.508s | 0 -> 1 | 通过 / 通过 | 0 / 通过 |

Done 时间是服务端日志中的启动阶段耗时，不是下载、安装和验证的总耗时。三个目标均完成 Minecraft/JVM metrics、非空 commonTags、Tick、显式 GC、entities 配置热重载及正常停机检查；无超时或中断。完整 `server.log` 补充检索未发现类加载或接口链接错误，包括 `ClassNotFoundException`、`NoClassDefFoundError`、`NoSuchMethodError`、`AbstractMethodError`、`IncompatibleClassChangeError`、`IllegalAccessError`、`LinkageError` 和 `UnsupportedClassVersionError`。

本次只运行上述三个版本，没有重新 build，没有修改源码、构建配置、目标矩阵、smoke 脚本或已有历史文档，没有提交或 push。测试写入限定于 `build/smoke`；`run` 仅只读使用已有 EULA，没有访问或修改实际 world/配置。

## 执行方式

工作目录为 `/root/dev/mc`。以下是三次实际调用，前两次仅通过 `multi_tool_use.parallel` 并发执行，等待两次完成后执行第三次。最多同时运行两个服务器 JVM。

```bash
env JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk node forge-exporter/tools/smoke-server.mjs --target forge-1.17.1 --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
env JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk node forge-exporter/tools/smoke-server.mjs --target forge-1.18 --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
env JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk node forge-exporter/tools/smoke-server.mjs --target forge-1.18.1 --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
```

三个目标开始前均不存在对应的 smoke 安装目录。全部使用首次官方下载安装，没有 `--skip-install`、额外重试、校验绕过或手工伪造安装 cache/marker。三个 smoke 命令均退出 0，installer 日志均包含 `The server installed successfully`。

- JDK 16：`/tmp/forge-exporter-jdks/jdk-16`，`java.log` 为 OpenJDK/Temurin `16.0.2+7`，版本日期 `2021-07-20`。
- JDK 17：`/usr/lib/jvm/java-17-openjdk`，`java.log` 为 OpenJDK `17.0.20.1+1`，版本日期 `2026-08-18`；运行日志报告 vendor 为 Arch Linux。
- installer 与服务端使用同一目标对应的 Java。服务端均为 `-Xms256M -Xmx2G @libraries/net/minecraftforge/forge/<MC>-<Loader>/unix_args.txt nogui`。
- Forge 1.17.1 的 installer 在 JDK 16 上直接成功；官方生成的 `unix_args.txt` 可直接启动，无需更换 installer Java、修改 module 参数或改动脚本。
- EULA 只复制用户已接受的 `/root/dev/mc/forge-exporter/run/eula.txt`，没有生成新的接受声明。原文件测试前后 SHA-256 一致，三个测试目录中的副本逐字节哈希相同。

```text
EULA SHA-256:
2b0dec5efaa72c8f567cc2ce23146dd9d83c01ce0fae7f5b3cab860195a8011b

tools/smoke-server.mjs SHA-256（测试前后未变化）:
5f0011e370533b8b7288d26fc34b594a00dc46c0c438401c3a9c08247dde621c
```

## 精确产物与安装器

以下路径相对于 `/root/dev/mc/forge-exporter`。每个当前 JAR 的 SHA-256 均与测试前值、`result.json.jarSha256`、该次证据目录中的 JAR 副本以及 `server/mods` 实际安装文件一致；三个 JAR 的加载器元数据版本均为 `2.4.0`。`archive.log` 同时证明包含入口类、`ExporterRuntime` 和 shaded Prometheus registry，`server.log` 记录实际发现并加载目标模组文件。

| 目标 | 当前 JAR | JAR SHA-256 |
| --- | --- | --- |
| forge-1.17.1 | `build/forge-1.17.1/libs/forgeexporter-2.4.0-forge-1.17.1.jar` | `702fcf0a1e965f5c0794288cbb4001fbbb7fd04c74a3c17bf2c4f6d6ae8c8aab` |
| forge-1.18 | `build/forge-1.18/libs/forgeexporter-2.4.0-forge-1.18.jar` | `1e5b44a9533720fae2da04f426a83a5551aeccfbebcdafa3fede22a96bef656e` |
| forge-1.18.1 | `build/forge-1.18.1/libs/forgeexporter-2.4.0-forge-1.18.1.jar` | `43d4e014e491b03e3242d2c1fafc118949cca533deade0e3f825938dec3626ee` |

官方 installer 的 URL 与实际下载文件 SHA-256 如下，结束后重新计算的文件哈希与结果记录一致。这些 SHA 是本次字节身份留证，不声称进行了额外的官方签名验证。

| 目标 | 官方 installer | SHA-256 |
| --- | --- | --- |
| forge-1.17.1 | [forge-1.17.1-37.1.1-installer.jar](https://maven.minecraftforge.net/net/minecraftforge/forge/1.17.1-37.1.1/forge-1.17.1-37.1.1-installer.jar) | `31f2319b1b9ca491aaccc020887240f8524a4ff2a8e0f8b795e17e889cbc043b` |
| forge-1.18 | [forge-1.18-38.0.17-installer.jar](https://maven.minecraftforge.net/net/minecraftforge/forge/1.18-38.0.17/forge-1.18-38.0.17-installer.jar) | `4b6d2a049b167f9e2ef095b45b5a78537e5884f9fcc051bfaabd2b0aa35165d2` |
| forge-1.18.1 | [forge-1.18.1-39.1.2-installer.jar](https://maven.minecraftforge.net/net/minecraftforge/forge/1.18.1-39.1.2/forge-1.18.1-39.1.2-installer.jar) | `ed75284affe9bd744e6ecc7d5cf6699b66f727fa892a8b591586271a7cf47059` |

## 证据目录

时间戳使用 UTC；`server.log` 的主机本地时间为 UTC+08:00。以下目录均位于仓库专用 scratch，清理 `build/smoke` 会删除这些本地证据。

| 目标 | UTC 开始 / 结束 | 本次证据目录 |
| --- | --- | --- |
| forge-1.17.1 | 12:55:31.869 / 12:57:40.954 | [build/smoke/forge-1.17.1/runs/2026-09-05T12-55-31.868Z](../build/smoke/forge-1.17.1/runs/2026-09-05T12-55-31.868Z/) |
| forge-1.18 | 12:55:31.880 / 12:57:33.960 | [build/smoke/forge-1.18/runs/2026-09-05T12-55-31.880Z](../build/smoke/forge-1.18/runs/2026-09-05T12-55-31.880Z/) |
| forge-1.18.1 | 12:57:59.279 / 12:59:23.712 | [build/smoke/forge-1.18.1/runs/2026-09-05T12-57-59.278Z](../build/smoke/forge-1.18.1/runs/2026-09-05T12-57-59.278Z/) |

每个目录实际包含：`result.json`、`java.log`、`download.log`、`installer.log`、`archive.log`、`metadata.log`、本次 JAR 副本、`server.log`、`gc-command.log`、`metrics.prom`、`metrics-gc.prom`、`metrics-off.prom` 和 `metrics-on.prom`。这三次未生成可归档的 `debug.log`，因此不将其列为可用证据。

收尾独立核验保存在 [build/smoke/forge-expansion-audit.json](../build/smoke/forge-expansion-audit.json)，检查时间为 `2026-09-05T13:01:45.670Z`，包括 JAR 四方哈希、installer/EULA 哈希、端口重新连接探测、进程 cwd 扫描和 `lslocks` 活动锁扫描。它是补充核验，不替代原脚本生成的 `result.json`。

## 指标与生命周期证据

- **Done 与实际加载**：三份 `server.log` 均记录准确的 MC/Forge 版本、`forgeexporter-2.4.0-<target>.jar`、`Done (...)!` 和 `Forge Exporter started`。
- **Minecraft/JVM metrics**：`metrics.prom` 含 `mc_tps`、`mc_entities`、`mc_loaded_chunks`、`mc_players_world`、四项 `mc_tick_duration_*`，以及 JVM memory/thread 样本。不是仅验证 HTTP 可连接。
- **commonTags**：初始抓取的全部非注释样本均包含对应 `server="smoke-<target>"`，不是空标签默认配置。
- **Tick**：三目标初始 `mc_tps` 均为 `20.0`；`mc_tick_duration_average` 原始值依次为 `636130.0`、`7230835.0`、`314614.0`，均为正，Tick/TPS 样本均有限。短时启动窗口内 min/median 为 `0.0`，不据此声称完成稳态性能测试。
- **显式 GC**：使用对应 JDK 的 `jcmd <pid> GC.run`，命令输出保留在 `gc-command.log`；`result.json.checks.gcPauseCounts` 均为 `{before: 0, after: 1}`，`metrics-gc.prom` 保留触发后的 pause counter。不是用启动时已有非零计数推断成功。
- **配置热重载**：一次原地写入将 entities 设为 false，端点仍有 TPS/loadedChunks 而 `mc_entities` 消失；随后设回 true，`mc_entities` 恢复。前后证据为 `metrics-off.prom` 和 `metrics-on.prom`，`reloadOff`/`reloadOn` 均为 true。
- **正常停止**：通过标准输入发送 `stop`，三目标均保存测试世界并退出 0，`signal=null`，`gracefulStop=true`，`portsClosed=true`。

| 目标 | 游戏端口 | metrics 端口 | 收尾重新探测 |
| --- | --- | --- | --- |
| forge-1.17.1 | 39267 | 42287 | 两者均 `ECONNREFUSED` |
| forge-1.18 | 45701 | 44509 | 两者均 `ECONNREFUSED` |
| forge-1.18.1 | 36115 | 38109 | 两者均 `ECONNREFUSED` |

三个目标的 smoke 排他 `lock` 文件均已由脚本释放；收尾扫描无测试目录中的残留进程或活动文件锁。世界的 `session.lock` 文件可以保留在 scratch，这不代表仍有操作系统文件锁。没有终止其它任务的 Java/Gradle 进程。

## 剩余告警与限制

本次只记录以下现象，没有为消除告警修改任何生产代码或验证脚本：

1. **SLF4J**：三目标启动时都有 `SLF4J: No SLF4J providers were found` 和 NOP logger 提示；1.18/1.18.1 在 exporter 启动附近还有 `SLF4J(W)` 形式的相同提示。没有阻止本次指标、GC 或重载检查，但不能视为日志 provider 已完整配置。
2. **告警汇总不完整**：现有脚本的 `runtimeWarnings` 只匹配特定模式，不收集全部 `/WARN` 或旧式 `SLF4J:`。因此 1.17.1 的数组为空不代表没有告警；本记录同时复核完整 `server.log`。
3. **首次配置纠正**：三目标均记录 `fml.toml`、`forge-common.toml`、`forgeexporter-common.toml` 和测试世界 `forge-server.toml` 的 correcting/default 提示。尤其 `server.advertiseDedicatedServerToLan` 从 false 被纠正为默认 null，不能声称该旧版配置键成功关闭 LAN 广播。游戏/metrics 的回环绑定及测试后端口关闭已独立验证；没有追加 LAN 广播验证。
4. **资源与命令告警**：三目标都有 `union:` assets/data `.mcassetsroot` 的 `uses unexpected schema`，以及 teleport 命令参数歧义提示。本次日志未见 exporter 缺失类/接口错误，也未见缺失模组 pack metadata 导致的失败。
5. **host TLS**：这三次 `download.log`、`installer.log` 和 `server.log` 中未见实际 TLS 握手、PKIX 或主机证书错误；未使用禁用 TLS 校验或替换信任库的手段。这不是对主机所有外部 HTTPS 路径的完整认证，未将其它运行的 host TLS 问题套用为本次故障。
6. **Loader 更新检查**：Forge 1.18 的更新检查返回 `BETA Current: 38.0.17 Target: 38.0.17`，1.17.1 为 `UP_TO_DATE`，1.18.1 为 `AHEAD`。按实际运行日志记录，不在本任务修改矩阵中的 channel 声明。

**未做 real players 或整合包验证。** 本次为仅安装 exporter 的隔离、无玩家服务端；没有真实玩家登录、跨维度移动、多模组混用、真实整合包、长期压力或跨版本升级存档测试。commonTags 与 players-world 样本通过不等于玩家事件链路已实测。测试世界位于 `build/smoke/<target>/server/smoke-world`，使用 `view-distance=2`、`simulation-distance=2` 和 `sync-chunk-writes=false`，不外推生产同步落盘、实际世界持久化或停机时延结论。
