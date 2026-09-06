# Neo-A：2.4.0 最终验证

## 结论

2026-09-05 执行当前工作区源码的最终验证，范围仅含下表 8 个 NeoForge 目标。**构建及 `verifyArchive` 为 8/8 成功；完整安装后 smoke 为 6/8 成功，1.21 和 1.21.2 存在正常停机阻断，不能宣称本组全部通过。**

全部受测模组版本为 **2.4.0**。本组没有修改任何已有 tracked 文件，没有提交或 push；唯一新增文档为本文件。构建与运行输出、审计数据均留在 `build/`。保留父任务与其他组已有修改，不修改构建插件、生产代码、缓存、EULA 或真实 `run/world`。

## 执行方式

工作目录 `/root/dev/mc`。先单独创建 `forge-exporter/build/verification-2.4.0`，逐目标先执行以下构建命令，读取日志确认 `> Task :platform:verifyArchive` 和 `BUILD SUCCESSFUL` 后，才运行该目标 smoke。所有任务均为一次调用，没有重跑失败目标，没有使用网络重试额度。

```bash
env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node forge-exporter/tools/build.mjs -Ptarget=<target> -PcoreTestJavaVersion=<matrix.java> build --max-workers=2 > forge-exporter/build/verification-2.4.0/<target>.build.log 2>&1

env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node forge-exporter/tools/smoke-server.mjs --target <target> --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 > forge-exporter/build/verification-2.4.0/<target>.smoke.log 2>&1
```

仅 1.20.4、1.21.1 在命令中额外使用 `--skip-install`，事前已核对 `.smoke-installed.json` 的官方安装器 URL 与矩阵 pin 完全匹配；其余六个目标没有 marker，均实际执行官方安装器，未加该选项。现有脚本内置 curl 重试参数未修改，本次没有观察到下载失败或实际重试。

外层每条 build/smoke 命令的工具 timeout 均为 650 秒；smoke 总预算 600 秒，正常停机局部预算沿用脚本的 45 秒。只通过 `multi_tool_use.parallel` 并发，最多两个目标、最多两个游戏 JVM；没有后台批量派生。构建使用父任务已隔离的 target shared 输出。

EULA 仅由现有脚本读取用户已接受的 `run/eula.txt` 并复制到测试目录，未代替用户接受。服务器、配置和测试世界限定为 `build/smoke/<target>/server`；其中 1.20.4、1.21.1 复用原有 scratch 世界。监听仅回环地址，游戏与指标各自动态选端口，JVM 参数 `-Xms256M -Xmx2G`。

## 版本与构建

统一入口实际使用 `/usr/lib/jvm/java-21-openjdk/bin/java`，OpenJDK **21.0.12.1+1** 运行 Gradle 8.13。游戏实际 JDK 从各次 `java.log`、`result.json.launch` 确认：17 组为 **17.0.20.1+1**，21 组为 **21.0.12.1+1**，均为 OpenJDK 64-Bit Server VM。`coreTestJavaVersion` 与表内 Java 主版本一致。

| 目标 | 实际 NeoForge pin | 通道 | 构建插件 | 游戏 Java | build 用时 | verifyArchive |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | 20.2.93 | Stable | NeoGradle | 17 | 54s | 执行成功 |
| neoforge-1.20.3 | 20.3.8-beta | **Beta** | NeoGradle | 17 | 54s | 执行成功 |
| neoforge-1.20.4 | 20.4.251 | Stable | **ModDev** | 17 | 50s | 执行成功 |
| neoforge-1.20.5 | 20.5.21-beta | **Beta** | NeoGradle | 21 | 4m 53s | 执行成功 |
| neoforge-1.20.6 | 20.6.141 | Stable | ModDev | 21 | 44s | 执行成功 |
| neoforge-1.21 | 21.0.167 | Stable | ModDev | 21 | 40s | 执行成功 |
| neoforge-1.21.1 | 21.1.249 | Stable | ModDev | 21 | 30s | 执行成功 |
| neoforge-1.21.2 | 21.2.1-beta | **Beta** | ModDev | 21 | 32s | 执行成功 |

1.20.4 保持 ModDev，没有改回 NeoGradle。1.20.2、1.20.3 的受测归档 `META-INF/mods.toml` 已独立读取：使用 `neoforge-early`、语言加载器 `[1,)`，`neoforge` 和 `minecraft` 两个依赖均为 `mandatory = true`，无 `type = ...` 字段；Minecraft 范围分别为 `[1.20.2]`、`[1.20.3]`。证据见各目标 `metadata.log`。

## 运行检查

下表所有目标均出现 Done，且游戏指标、JVM 内存和线程指标、实际正 tick、所有样本上的非空 `server="smoke-<target>"` tags、强制 GC 后计数增长、entities 热重载 off/on 全部通过。初次快照分别为 69、69、69、72、69、69、72、72 条样本。另行读取 `metrics.prom`、`metrics-off.prom`、`metrics-on.prom` 复核了 tags、正 tick 和开关状态，不只依赖汇总布尔值。

| 目标 | Done 耗时 | GC 暂停计数前→后 | reload off/on | stop 退出码 | smoke 结果 | 游戏/指标端口 |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | 17.764s | 1→2 | 通过 | 0 | verified | 39813 / 34205 |
| neoforge-1.20.3 | 17.171s | 0→2 | 通过 | 0 | verified | 40993 / 39649 |
| neoforge-1.20.4 | 11.389s | 0→3 | 通过 | 0 | verified | 39961 / 41743 |
| neoforge-1.20.5 | 5.367s | 1→2 | 通过 | 0 | verified | 40847 / 43049 |
| neoforge-1.20.6 | 9.507s | 0→1 | 通过 | 0 | verified | 45277 / 33785 |
| neoforge-1.21 | 11.416s | 0→1 | 通过 | **未取得，45s 超时** | **failed** | 42213 / 39907 |
| neoforge-1.21.1 | 2.818s | 1→2 | 通过 | 0 | verified | 35249 / 34545 |
| neoforge-1.21.2 | 3.594s | 1→2 | 通过 | **未取得，45s 超时** | **failed** | 33087 / 38951 |

GC 为 `mc_jvm_gc_pause_seconds_count` 全部标签组合的计数之和，调用当前游戏 JDK 的 `jcmd <pid> GC.run` 后等待增长；不是用“已有非零计数”替代增量验证。证据包含 `gc-command.log`、`metrics-gc.prom` 与 `result.json.checks.gcPauseCounts`。

六个 verified 目标均在退出码 0 后通过脚本的游戏、指标双端口关闭检查。两个 failed 目标没有 `gracefulStop`、`portsClosed` 成功字段，也没有正常退出码；它们最终端口关闭是**失败清理后**的独立核查，不计入正常停机通过。

八个目标的 `server.log` 与已复制 `debug.log` 均独立搜索过 `ClassNotFoundException`、`NoClassDefFoundError`，未发现匹配，尤其没有 exporter CNF。失败目标虽未走到脚本最终 CNF 检查，仍完成了这项人工辅助审计。

## 停机阻断

- **neoforge-1.21 / 21.0.167**：`server.log` 第 58 行记录 stop，第 68 行已完成 `All dimensions are saved`；第 69 行起为 45 秒等待失败后的线程转储。第 312 行有 `DestroyJavaVM`，第 356 行起仍有非 daemon 的 `pool-5-thread-1` 等待 `ScheduledThreadPoolExecutor$DelayedWorkQueue.take`。结果为 `Timeout waiting for graceful stop`。
- **neoforge-1.21.2 / 21.2.1-beta**：第 67 行已保存所有维度，第 68 行起为超时线程转储；第 338 行有 `DestroyJavaVM`，第 364 行起同样保留非 daemon 的 `pool-5-thread-1`，等待同类调度队列。结果同为 `Timeout waiting for graceful stop`。

这两项不是下载问题，没有网络重试，也没有为取得绿色结果扩大停机阈值、修改生产代码或篡改结果。脚本已按其 finally 清理逻辑终止受控进程组并移除目标锁。两份转储提示停机后存在非 daemon 调度线程，但仅凭当前栈无法确定线程归属及根因，也尚未通过重复实验确立确定性；应由父任务单独处理，不能将线程名称直接归因为 exporter 或 Loader 缺陷。

## 归档身份

以下完整 SHA-256 对每个目标均同时匹配：当前构建 JAR、安装目录 JAR、原始 run 证据 JAR、最终证据副本 JAR，以及 `result.json.jarSha256`。所有 `jarVersion` 为 `2.4.0`。审计时间为 **2026-09-05T14:22:04.867Z**。

以 `<target>` 和 `forgeexporter-2.4.0-<target>.jar` 展开以下路径，仓库根为 `/root/dev/mc/forge-exporter`：

- currentJar：`build/<target>/libs/forgeexporter-2.4.0-<target>.jar`
- installedJar：`build/smoke/<target>/server/mods/forgeexporter-2.4.0-<target>.jar`
- 原始证据：下节所列 `build/smoke/<target>/runs/<时间>/forgeexporter-2.4.0-<target>.jar`
- 最终证据副本：`build/verification-2.4.0/<target>.evidence/forgeexporter-2.4.0-<target>.jar`

| 目标 | 模组 JAR SHA-256 |
| --- | --- |
| neoforge-1.20.2 | `4cfdc683e4d703293cd59298a4589bd87ff61d5f703f3ba56e5e2c1da53b33f4` |
| neoforge-1.20.3 | `a7530efcb978c2b95dd8c6adf26d2d5419edb88d0b0d149046194852d80315b2` |
| neoforge-1.20.4 | `19db494c76961086fe121fe9826e438b98d41e1ce69ad05fbb1ae899bb84536f` |
| neoforge-1.20.5 | `f04677104a65ec3aae6afc2aaae466e7a0209c6aa47a09990b61f6c6d91f4aee` |
| neoforge-1.20.6 | `eec8203801bafcb6f1dbdbaaa87e7f10a9e07d53ea60b62a533470d9b71cf1df` |
| neoforge-1.21 | `48d35fcf68c8a4a4537b2b849b561d7b32c9b6ed8f9377cac6befa31a58e7df1` |
| neoforge-1.21.1 | `041312fe045c57ff11a0b6b33a89941176ccf5767fd1c7db23b20994b5947bf4` |
| neoforge-1.21.2 | `592f9eab75d29781f12a823c8c2eed4cbc9077da6952f600fe22fb7f48383afb` |

安装器 URL 格式为 `https://maven.neoforged.net/releases/net/neoforged/neoforge/<pin>/neoforge-<pin>-installer.jar`。下表是本次安装记录或复用 marker 中的完整 SHA-256，均与本次结果字段匹配；复用 marker 不等于重新下载验证官方远端字节。

| 目标 | 安装器 SHA-256 |
| --- | --- |
| neoforge-1.20.2 | `f2badd12f9e5d0cef4d2c9143d1ae2e008345fa7438e89cee629c13e33de00c7` |
| neoforge-1.20.3 | `d59ba6f0c867ddaafe0247ba7ddf527389897806795b9bd543a2c4313695f9d7` |
| neoforge-1.20.4 | `ba50598a03d733d7483fdcefd49e3acf4667210fd84ca9531f90cba68897fe44` |
| neoforge-1.20.5 | `a7161d984a5f72395c53557e546e555290f1e2f4a7e4b3b701a0f9a21509b66e` |
| neoforge-1.20.6 | `ad9e9af2c321f87d143b6907318fb0b8ebdfeaf529edc76a97fe5dce0e5b8ceb` |
| neoforge-1.21 | `41f27bce9874fdb51040eb76ca89830c49e0dd0be4261a9dabbab3cd7c9f1687` |
| neoforge-1.21.1 | `d88b448eab73cd65bdf1720844a4828262de30a15fc71bd04dd81acc61c5399a` |
| neoforge-1.21.2 | `e4b6e64c9192e3baacb6223bfaa65ce2d677b4f4ad74ac051335681fd6a70e34` |

## 证据索引

各目标原始 run 位于 `build/smoke/<target>/runs/<下表时间>/`。整目录已复制到 `build/verification-2.4.0/<target>.evidence/`，另加 `installation-marker.json`、`final-audit.json`。包含原始 `result.json`、`server.log`、`debug.log`、JAR、`archive.log`、`metadata.log`、`java.log`、GC 与四份指标快照；实际安装的目标另有下载和安装日志。副本中的 `result.json.recordDir` 保持原始路径，未篡改。

| 目标 | 原始 run 时间目录 | 最终结果副本 |
| --- | --- | --- |
| neoforge-1.20.2 | 2026-09-05T14-02-41.561Z | [result.json](../build/verification-2.4.0/neoforge-1.20.2.evidence/result.json) |
| neoforge-1.20.3 | 2026-09-05T14-02-41.578Z | [result.json](../build/verification-2.4.0/neoforge-1.20.3.evidence/result.json) |
| neoforge-1.20.4 | 2026-09-05T14-10-19.197Z | [result.json](../build/verification-2.4.0/neoforge-1.20.4.evidence/result.json) |
| neoforge-1.20.5 | 2026-09-05T14-10-19.201Z | [result.json](../build/verification-2.4.0/neoforge-1.20.5.evidence/result.json) |
| neoforge-1.20.6 | 2026-09-05T14-13-20.916Z | [result.json](../build/verification-2.4.0/neoforge-1.20.6.evidence/result.json) |
| neoforge-1.21 | 2026-09-05T14-13-20.921Z | [result.json](../build/verification-2.4.0/neoforge-1.21.evidence/result.json) |
| neoforge-1.21.1 | 2026-09-05T14-18-27.331Z | [result.json](../build/verification-2.4.0/neoforge-1.21.1.evidence/result.json) |
| neoforge-1.21.2 | 2026-09-05T14-18-27.337Z | [result.json](../build/verification-2.4.0/neoforge-1.21.2.evidence/result.json) |

构建和 smoke 外层日志固定为 `build/verification-2.4.0/<target>.build.log`、`<target>.smoke.log`。全组独立审计为 [neo-a-audit.json](../build/verification-2.4.0/neo-a-audit.json)，记录精确路径、四份哈希、原始检查字段、独立指标检查和清理结果。证据位于 ignored build 目录，未提交，需要发布留档时由父任务一并收集。

## 告警与限制

- 1.20.2、1.20.3 出现 `Missing metadata in pack mod:forgeexporter`、`Missing data pack mod:forgeexporter`；early Loader 依赖声明正确不代表资源包元数据无告警。另有 FML 内部库缺少 `mods.toml` 的扫描告警。上述情况没有阻断此次运行指标验证，仍应保留在发布说明或后续处理列表。
- 所有目标有 SLF4J 无 provider、使用 NOP logger 的提示，以及不同程度的配置自动补默认值、`union:` 资源 URL schema、终端能力告警。1.20.5、1.20.6 另有 Log4j package scanning 弃用提示；构建日志有 Gradle 弃用功能提示。
- 1.20.4、1.21.1 的旧 scratch 世界记录 `forgeexporter (version 2.3.0 -> 2.4.0)` 版本差异告警。当前模组实际为 2.4.0，已通过哈希和归档元数据核实；不是错装 2.3.0。
- 新安装的官方处理日志含第三方类的 `Can't Find Class` 扫描信息，安装器仍以 0 退出且服务器实际启动；这与受测游戏运行日志中的 exporter CNF 是不同检查项，不能混淆。
- 1.21、1.21.2 正常停机超时是阻断项，不因其余检查通过而降为普通告警。未做根因修复或重复压力实验。
- 未进行真人客户端连接、多人在线、大型整合包、多模组共存、长时间稳定性或生产世界测试；Beta Loader 仅代表表内精确 pin 的本次结果，不推导其他 Beta 或稳定版本兼容性。
- 测试使用小视距、最多 1 名玩家、无实际玩家、`sync-chunk-writes=false`。不覆盖真实同步持久化停机耗时、生产磁盘负载或大世界保存可靠性。

## 清理确认

2026-09-05T14:22:04.867Z 起独立检查 `/proc` 中的本组目标工作目录及 target 命令参数：**本组 8 个目标均无进程残留、无 `build/smoke/<target>/lock`、16 个游戏/指标 TCP 端口均返回拒绝连接**。世界目录中的常规 `session.lock` 文件即使保留也不等于活动锁，不作删除。没有停止父任务、其他组或真实服务进程。

两个失败目标依赖脚本强制清理退出，不能报告为 `stop 0`。本组最终交付状态：**8 个构建可用，6 个完整运行验证通过，2 个停机阻断待父任务处理。**
