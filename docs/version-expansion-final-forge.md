# Forge 2.4.0 最终构建与实际运行验证

## 结论与范围

2026-09-05（UTC）从当前 `gradle/targets.json` 按 `loader == "forge"` 筛选全部 12 个目标，逐目标重新执行完整 `build`，确认 `:platform:verifyArchive` 输出当前可安装归档路径，再运行已安装正式服务端的实际 smoke。**12/12 构建成功，12/12 smoke 为 `verified`，全部产物版本为 2.4.0，全部 Forge 加载器渠道为 stable，Beta 数量为 0。**

本报告是当前产物的最终记录。[forge-expansion-builds.md](forge-expansion-builds.md) 与 [forge-expansion-runtime.md](forge-expansion-runtime.md) 是中间记录，未覆盖，不应将其中旧哈希或旧运行结果替代本次证据。验证采用父任务已经修复的按 target 隔离共享模块输出及 Forge 1.19.4+ pack 字段的当前工作区源码；本组未改生产源码、未运行其他组目标、未 commit/push。除本报告外，仅生成或更新被忽略的构建、隔离 smoke 和验证证据文件。

**日志覆盖例外：Forge 1.17.1、1.18、1.18.1 在指定默认启动方式下没有生成独立 `logs/debug.log`，证据目录中同样不存在该文件。已扫描其完整 `server.log` 与 `latest.log`，但不能把缺失的 debug 文件报告为“扫描通过”。其余 9 个目标同时扫描了 server、latest、debug 三种日志。**所有实际存在且已扫描的日志均无 exporter 相关 `ClassNotFoundException` / `NoClassDefFoundError`，无缺 pack 元数据错误。若验收要求每目标必须提供独立 debug 文件，这三个目标仍有该项证据缺口；运行功能检查本身均通过。

## 执行方式

工作目录为 `/root/dev/mc`。每条外层工具调用超时为 650 秒，每个 smoke 总预算为 600 秒。并行仅通过 `multi_tool_use.parallel`，每批两个不同目标，同目标先构建后 smoke，没有同目标并发；本组最多两个服务端 VM。构建使用 `--max-workers=2`，没有跳过归档校验或测试。

每目标实际使用下列完整环境和命令，`<java>` 取该目标矩阵值：

```bash
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs \
  -Ptarget=<target> -PcoreTestJavaVersion=<java> build --max-workers=2

env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs \
  --target <target> --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
```

运行前逐目标检查 `.smoke-installed.json` 与当前官方安装器 URL 是否匹配。Forge 1.16.5、1.17.1、1.18、1.18.1、1.18.2、1.19.2、1.20.1 已匹配，smoke 追加 `--skip-install`。Forge 1.19、1.19.1、1.19.3、1.19.4、1.20 未匹配，省略该参数并成功完成正式安装。所有调用首次成功，没有外层网络失败重试，没有绕过或伪造校验。

构建和 smoke 的完整标准输出及错误通过 `set -o pipefail` 与 `tee` 留存，路径相对仓库根目录：

- 构建：`build/verification-2.4.0/<target>.build.log`。
- Smoke：`build/verification-2.4.0/<target>.smoke.log`，内容与该轮 `result.json` 深度比较一致。
- 最终独立复核：[forge-final-audit.json](../build/verification-2.4.0/forge-final-audit.json)，复核时间为 `2026-09-05T14:19:06.262Z`。

Gradle 统一入口实际运行于 OpenJDK `21.0.12.1+1`，`/usr/lib/jvm/java-21-openjdk/bin/java`。游戏及 core 测试选择矩阵要求的 Java 主版本，不将 Gradle JDK 21 混写为游戏 JDK：

| 标识 | 实际服务端 JDK | Java 可执行文件 |
| --- | --- | --- |
| J8 | OpenJDK 1.8.0_504-b01 | `/usr/lib/jvm/java-8-openjdk/bin/java` |
| J16 | Temurin 16.0.2+7 | `/tmp/forge-exporter-jdks/jdk-16/bin/java` |
| J17 | OpenJDK 17.0.20.1+1 | `/usr/lib/jvm/java-17-openjdk/bin/java` |

各轮 `java.log`、`result.java`、`result.launch` 保存实际版本与启动命令。

## 逐目标运行结果

以下每行均已通过本轮 build 与 verifyArchive。GC 是强制 `jcmd <pid> GC.run` 前后 `mc_jvm_gc_pause_seconds_count` 样本总和，不以既有非零计数代替增长验证。端口顺序为游戏/指标；下列端口均在正常停机后及最终复核时关闭。

| 目标 | Forge 版本 | 渠道 / Beta | JDK / coreTestJavaVersion | GC 前→后 | 退出码 | 双端口 | 独立 debug.log |
| --- | --- | --- | --- | --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | stable / 否 | J8 / 8 | 0→2 | 0 | 35871 / 37037 | 已扫描 |
| forge-1.17.1 | 37.1.1 | stable / 否 | J16 / 16 | 0→1 | 0 | 42569 / 45099 | 未生成 |
| forge-1.18 | 38.0.17 | stable / 否 | J17 / 17 | 0→1 | 0 | 41269 / 33927 | 未生成 |
| forge-1.18.1 | 39.1.2 | stable / 否 | J17 / 17 | 0→2 | 0 | 42995 / 46335 | 未生成 |
| forge-1.18.2 | 40.3.12 | stable / 否 | J17 / 17 | 0→1 | 0 | 32997 / 39929 | 已扫描 |
| forge-1.19 | 41.1.0 | stable / 否 | J17 / 17 | 1→2 | 0 | 41731 / 38491 | 已扫描 |
| forge-1.19.1 | 42.0.9 | stable / 否 | J17 / 17 | 0→1 | 0 | 43511 / 45535 | 已扫描 |
| forge-1.19.2 | 43.5.2 | stable / 否 | J17 / 17 | 0→1 | 0 | 42261 / 36391 | 已扫描 |
| forge-1.19.3 | 44.1.23 | stable / 否 | J17 / 17 | 0→1 | 0 | 44949 / 37843 | 已扫描 |
| forge-1.19.4 | 45.4.5 | stable / 否 | J17 / 17 | 0→2 | 0 | 42795 / 43803 | 已扫描 |
| forge-1.20 | 46.0.14 | stable / 否 | J17 / 17 | 0→2 | 0 | 39715 / 46053 | 已扫描 |
| forge-1.20.1 | 47.4.23 | stable / 否 | J17 / 17 | 0→2 | 0 | 35017 / 45123 | 已扫描 |

12 个目标均实际观察到服务端 `Done (...)!`；抓取到了 Minecraft TPS、entities、loaded_chunks、players_world、tick_duration_average/min/max/median 及 JVM memory/threads 样本；tick 平均耗时为正且 tick 数值有限；初始抓取的全部样本均保留非空 `server="smoke-<target>"` 标签。强制 GC 命令成功，随后暂停计数增长；修改实体指标开关后，关闭阶段实体指标消失而 TPS/区块指标仍在，恢复阶段实体指标重新出现。最后输入 `stop`，服务端退出码均为 0，双端口关闭，未超时或中断。

这些结论由 `result.json` 与 `server.log`、`metrics.prom`、`metrics-gc.prom`、`metrics-off.prom`、`metrics-on.prom`、`gc-command.log` 支撑。GC 前值保存在 `result.checks.gcPauseCounts.before`；脚本没有单独保存紧邻 GC 命令前那次抓取的完整文本，不能把稍早的 `metrics.prom` 当成同一时刻抓取。

## 最终 SHA-256 与证据

下表每个 SHA-256 均已同时与以下四处核对一致：当前 `build/<target>/libs/forgeexporter-2.4.0-<target>.jar`、本轮证据目录中的同名 JAR、`build/smoke/<target>/server/mods/` 中安装的同名 JAR，以及本轮 `result.json` 的 `jarSha256`。不是按文件名推断一致，也不是沿用中间记录。

| 目标 | 最终 SHA-256 | 本轮 result.json |
| --- | --- | --- |
| forge-1.16.5 | `f2e2742b25219a22059ea7856042728fed11a159aeb5d9d3bff71f0fa4b35edc` | [2026-09-05T14-01-05.011Z](../build/smoke/forge-1.16.5/runs/2026-09-05T14-01-05.011Z/result.json) |
| forge-1.17.1 | `702fcf0a1e965f5c0794288cbb4001fbbb7fd04c74a3c17bf2c4f6d6ae8c8aab` | [2026-09-05T14-01-05.017Z](../build/smoke/forge-1.17.1/runs/2026-09-05T14-01-05.017Z/result.json) |
| forge-1.18 | `1e5b44a9533720fae2da04f426a83a5551aeccfbebcdafa3fede22a96bef656e` | [2026-09-05T14-03-44.835Z](../build/smoke/forge-1.18/runs/2026-09-05T14-03-44.835Z/result.json) |
| forge-1.18.1 | `43d4e014e491b03e3242d2c1fafc118949cca533deade0e3f825938dec3626ee` | [2026-09-05T14-03-44.885Z](../build/smoke/forge-1.18.1/runs/2026-09-05T14-03-44.885Z/result.json) |
| forge-1.18.2 | `3abc07b5d662ad90dec031962ffd83cfe86e04f31255d441c8122c93cee46213` | [2026-09-05T14-07-10.738Z](../build/smoke/forge-1.18.2/runs/2026-09-05T14-07-10.738Z/result.json) |
| forge-1.19 | `100f112d7fed4dc09502eb4779acbdf320a84df14920210775935585eb03ff7a` | [2026-09-05T14-07-10.746Z](../build/smoke/forge-1.19/runs/2026-09-05T14-07-10.746Z/result.json) |
| forge-1.19.1 | `29069085b85a7d92f41ef069737c7d6ac1fdd3ca68dd4c6af6c1621fc72f6fa7` | [2026-09-05T14-10-15.461Z](../build/smoke/forge-1.19.1/runs/2026-09-05T14-10-15.461Z/result.json) |
| forge-1.19.2 | `cda875a8ed6bebc85f48ced6e9d5f7763e171dca98e30ec219198d68f9a7d0b3` | [2026-09-05T14-10-15.468Z](../build/smoke/forge-1.19.2/runs/2026-09-05T14-10-15.468Z/result.json) |
| forge-1.19.3 | `38845a4adb59cd2b402c836241bbbbb7d277ed22a85e95cb52f60207943d2ee0` | [2026-09-05T14-13-10.766Z](../build/smoke/forge-1.19.3/runs/2026-09-05T14-13-10.766Z/result.json) |
| forge-1.19.4 | `4f27a3bd1bcb4ddb578a3101a67cfc1ee389518242c61656804bf95e432ee435` | [2026-09-05T14-13-10.769Z](../build/smoke/forge-1.19.4/runs/2026-09-05T14-13-10.769Z/result.json) |
| forge-1.20 | `e8e233b7a3505333cc97e19ba508ec684e8ca2e22391c4223520ec2668017585` | [2026-09-05T14-16-35.433Z](../build/smoke/forge-1.20/runs/2026-09-05T14-16-35.433Z/result.json) |
| forge-1.20.1 | `1c720a7e40f2095ecff9a72be803b8b59576bf40cd16002f3d387bd9e0e15a45` | [2026-09-05T14-16-35.439Z](../build/smoke/forge-1.20.1/runs/2026-09-05T14-16-35.439Z/result.json) |

每个 result 链接所在目录就是本轮证据目录，含固定 JAR 副本、`archive.log`、`metadata.log`、`java.log`、运行日志与四份指标快照；最终复核另从本次隔离服务器复制 `latest.log`，从当前 JAR 解出 `pack.mcmeta` 留证。实际发生安装的目标还保留 `download.log`、`installer.log`；安装器 URL 与 SHA-256 记录于 result。

## Pack 元数据复核

对每个最终 JAR 用 `unzip -p <jar> pack.mcmeta` 读取并按 JSON 解析，校验实际适用字段和值与当前矩阵一致。

| 目标 | 字段风格 | 资源格式 | 数据格式 |
| --- | --- | --- | --- |
| forge-1.16.5 | 旧字段 | 6 | 6 |
| forge-1.17.1 | 旧字段 | 7 | 7 |
| forge-1.18 | 旧字段 | 8 | 8 |
| forge-1.18.1 | 旧字段 | 8 | 8 |
| forge-1.18.2 | 旧字段 | 8 | 9 |
| forge-1.19 | 旧字段 | 9 | 10 |
| forge-1.19.1 | 旧字段 | 9 | 10 |
| forge-1.19.2 | 旧字段 | 9 | 10 |
| forge-1.19.3 | 旧字段 | 12 | 10 |
| forge-1.19.4 | 枚举字段 | 13 | 12 |
| forge-1.20 | 枚举字段 | 15 | 15 |
| forge-1.20.1 | 枚举字段 | 15 | 15 |

旧字段为 `forge:resource_pack_format` / `forge:data_pack_format`。Forge 1.19.4、1.20、1.20.1 使用 `forge:client_resources_pack_format` / `forge:server_data_pack_format`，没有将这些版本缺少旧字段误报为 missing old key。最终运行日志未出现缺 pack 元数据告警。

## 清理、告警与限制

最终逐目标回环 TCP 复查确认全部 24 个端口关闭；12 个 `build/smoke/<target>/lock` 均不存在，未通过删除别人的锁来获得该状态。扫描 `/proc` 的工作目录与启动参数，没有本组 Forge 服务端、安装器或构建入口残留。随后单独枚举 Java 进程，仅见其他组的 NeoForge 1.21.2 服务端，本组未停止或干预它。构建日志表明使用 single-use Gradle daemon 并在构建结束停止，没有执行会影响其他组的全局 `gradle --stop` 或 Java 清理命令。

EULA 仅从用户已有的 `/root/dev/mc/forge-exporter/run/eula.txt` 读取并复制，逐目标核对副本字节哈希一致。没有修改真实 `run/world`、真实配置或 EULA。服务端文件操作全部位于专用 `build/smoke/<target>/server`；测试世界可以复用。

保留非致命告警：Forge 1.18 至 1.20.1 的 `runtimeWarnings` 为 SLF4J 无 provider、回退 NOP logger；1.16.5、1.17.1 的该数组为空。这不表示所有日志完全无告警。构建存在 Gradle 弃用提示，1.19.2、1.19.4、1.20.1 存在 Forge 加载上下文 API 的 removal 编译警告，均未阻止构建或运行。三个目标的独立 debug 日志缺口见报告开头，未伪造或复制其他轮次日志填补。

运行验证不等于真实玩家或大型整合包测试。本轮是无玩家连接、仅安装 exporter 的隔离服务端 smoke，使用回环地址、低视距、`-Xms256M -Xmx2G` 及 `sync-chunk-writes=false`；不覆盖真实玩家登录/游玩、复杂模组兼容、长期压力与内存稳定性、生产世界持久化、同步区块写入下的停机耗时、外网访问或安全部署。GC 增长证明本轮强制回收事件对应的指标链路工作，不构成长期性能保证。
