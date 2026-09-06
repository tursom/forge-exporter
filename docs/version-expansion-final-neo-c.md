# Neo-C 2.4.0 最终验证报告

> 阶段记录：本页保留首次实服结果。后续 1.21.7 已使用绝对世界路径启动参数通过完整 smoke，见 [整体扩展验证](version-expansion-validation.md)；本页原始失败继续留证。

## 结论与范围

2026-09-05 UTC 续跑最终组 B 尚未执行的 9 个目标。**9/9 build 与 verifyArchive 通过；8/9 本轮 installed-server smoke 完整通过；1/9 为 build-only，实服启动失败。没有未执行目标。**

- 运行 pass：`neoforge-1.21.8`、`neoforge-1.21.9`、`neoforge-1.21.10`、`neoforge-1.21.11`、`neoforge-26.1`、`neoforge-26.1.1`、`neoforge-26.1.2`、`neoforge-26.2`。
- build-only：`neoforge-1.21.7`，在 Done 前复现 NightConfig 3.8.2 重复相对世界路径写回失败。已保留失败 result、当前 JAR 与日志，未修 harness、未补目录绕过、未重试覆盖失败。
- 本轮 26.2 新 run 为 `2026-09-05T15-04-55.265Z`，不是历史 Java 25 成功记录。
- 只新增本报告。未修改其它 tracked 文件、旧报告或源码；未提交、未 push。未操作父诊断负责的 `1.21`、`1.21.2`、`1.21.5`、`1.21.6` 四个目标。
- 服务端写入仅限各目标 `build/smoke` 临时空间；真实 `run` 未写入，原脚本只读取并复制用户已有 `run/eula.txt`。

## 命令与环境

工作目录 `/root/dev/mc`。每目标先执行以下 build，退出 0 后读取日志确认实际出现 `:platform:verifyArchive` 和 `Verified installable archive`，再执行 smoke。所有命令的外层 bash 工具 timeout 为 **650 秒**；smoke 真实参数为 **`--timeout 600`**。

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs \
  -Ptarget=<target> -PcoreTestJavaVersion=<matrix.java> build --max-workers=2 \
  > forge-exporter/build/verification-2.4.0/<target>.build.log 2>&1
```

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs \
  --target <target> --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 \
  > forge-exporter/build/verification-2.4.0/<target>.smoke.log 2>&1
```

仅 `1.21.8`、`1.21.11`、`26.2` 在上述 smoke 参数末尾添加了 `--skip-install`：预检安装 marker 的官方 URL 与当前完整 loader pin 匹配。其它 6 个目标没有 marker，均执行下载和安装，并由脚本成功安装后创建 marker。结束时逐一复算安装器 JAR SHA-256，与 marker 和本轮 result 的安装器 hash 比较一致。无人工网络重试或伪造安装状态。

目标并发仅使用 `multi_tool_use.parallel`，每批至多两个目标，批次为 `1.21.7 / 1.21.8`、`1.21.9 / 1.21.10`、`1.21.11 / 26.1`、`26.1.1 / 26.1.2`，最后单独 `26.2`。每批 build 完成并核实归档后再进入该批 smoke。1.21.7 的已知同类失败没有中止剩余目标；没有遇到其它确定性源码构建错误。

全部目标使用 ModDev。构建入口固定由 `/usr/lib/jvm/java-21-openjdk/bin/java` 启动 Gradle；1.21 系列使用 Gradle **8.13**、`coreTestJavaVersion=21`，26 系列使用 Gradle **9.2.1**、`coreTestJavaVersion=25`。26 系列的 Java 25 是工具链、核心测试及实服 JDK，不表示 Gradle 自身由 Java 25 启动。

实际实服 JDK 来自各 run 的 `java.log`、`result.json.java` 和 `launch`，不是仅抄矩阵：

- J21：`/usr/lib/jvm/java-21-openjdk/bin/java`，OpenJDK **21.0.12.1+1**，版本日期 `2026-08-18`，64-Bit Server VM。
- J25：`/tmp/forge-exporter-jdks/jdk-25/bin/java`，Temurin **25.0.4.1+1-LTS**，版本日期 `2026-08-18`，64-Bit Server VM。

## 逐目标验收

下表的运行 pass 包含 Done、Minecraft/JVM 指标、公共 tags、tick 推进、强制 GC 增量、entities 重载 off/on、`stop` 退出 0、双端口关闭和 exporter 类加载错误检查。build-only 不等于跳过 smoke，而是实际运行失败。

| 目标 | 完整 NeoForge pin / channel | Gradle / actualJDK | 安装方式 | build / verifyArchive | GC 前→后 | 本轮运行结果 |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.21.7 | 21.7.25-beta / **beta** | 8.13 / J21 | 新安装 | 通过 / 通过，32s | 未到达 | **build-only，Done 前失败** |
| neoforge-1.21.8 | 21.8.54 / stable | 8.13 / J21 | marker 匹配，skip-install | 通过 / 通过，28s | 1→2 | **运行 pass** |
| neoforge-1.21.9 | 21.9.16-beta / **beta** | 8.13 / J21 | 新安装 | 通过 / 通过，43s | 1→3 | **运行 pass** |
| neoforge-1.21.10 | 21.10.64 / stable | 8.13 / J21 | 新安装 | 通过 / 通过，42s | 0→2 | **运行 pass** |
| neoforge-1.21.11 | 21.11.45 / stable | 8.13 / J21 | marker 匹配，skip-install | 通过 / 通过，29s | 1→2 | **运行 pass** |
| neoforge-26.1 | 26.1.0.19-beta / **beta** | 9.2.1 / J25 | 新安装 | 通过 / 通过，31s | 0→2 | **运行 pass** |
| neoforge-26.1.1 | 26.1.1.15-beta / **beta** | 9.2.1 / J25 | 新安装 | 通过 / 通过，31s | 0→2 | **运行 pass** |
| neoforge-26.1.2 | 26.1.2.103 / stable | 9.2.1 / J25 | 新安装 | 通过 / 通过，34s | 2→3 | **运行 pass** |
| neoforge-26.2 | 26.2.0.76 / stable | 9.2.1 / J25 | marker 匹配，skip-install | 通过 / 通过，31s | 1→2 | **本轮新运行 pass** |

8 个运行 pass 的 `result.json` 均包含 `done=true`、`jvmMetrics=true`、`commonTags=true`、`ticking=true`、`gcPause=true`、`reloadOff=true`、`reloadOn=true`、`gracefulStop=true`、`portsClosed=true`、`noExporterClassloaderErrors=true`，`exit={code:0,signal:null}`，smoke 命令退出 0。全部 9 个 run 均为 `timedOut=false`、`interrupted=false`。

Minecraft 样本包括 `mc_tps`、`mc_entities`、`mc_loaded_chunks`、`mc_players_world`、`mc_tick_duration_average`、`mc_tick_duration_min`、`mc_tick_duration_max`、`mc_tick_duration_median`，另检查 JVM memory/threads。全部样本保留 `server="smoke-<target>"`，tick duration 平均值为正且 tick 数值有限。

GC 数值是 `mc_jvm_gc_pause_seconds_count` 所有样本之和，比较 `jcmd GC.run` 前后的增量，不是仅判断已有计数非零。8 份 `gc-command.log` 均为 `Command executed successfully`；独立重读 `metrics-gc.prom` 复算 after 值与 result 一致。还独立确认 `metrics-off.prom` 无 entities、`metrics-on.prom` 已恢复 entities。增量可能同时包含自然 GC，不声称每次恰好增加 1。

## 本轮哈希与证据

2026-09-05T15:06:37Z 复核时，对每个目标重新计算下面三份 JAR 的 SHA-256，并与本轮 result 比对，**9/9 四方一致**。本轮 `.smoke.log` 按 JSON 解析后也与该 run 的 `result.json` 完全一致。元数据版本均为 **2.4.0**。

- current：`build/<target>/libs/forgeexporter-2.4.0-<target>.jar`。
- evidence：`build/smoke/<target>/runs/<run>/forgeexporter-2.4.0-<target>.jar`。
- installed：`build/smoke/<target>/server/mods/forgeexporter-2.4.0-<target>.jar`。
- result：`build/smoke/<target>/runs/<run>/result.json` 中的 `jarSha256`。

表中 run 链接直接指向本轮 result，不取其它历史目录；即使失败的 1.21.7 也保留完整 hash 绑定。

| 目标 | current = evidence = installed = result SHA-256 | 本轮 run / result |
| --- | --- | --- |
| neoforge-1.21.7 | `b2cd1e5a3e4fcc99b563b4db26d9e12d954c04def0d464165517e03d671bbc15` | [2026-09-05T14-54-13.505Z](../build/smoke/neoforge-1.21.7/runs/2026-09-05T14-54-13.505Z/result.json) |
| neoforge-1.21.8 | `ec0c64049eb4fedc30ee831577f530fe413f9187c3d5d8ff10553681d5205aac` | [2026-09-05T14-54-13.508Z](../build/smoke/neoforge-1.21.8/runs/2026-09-05T14-54-13.508Z/result.json) |
| neoforge-1.21.9 | `a16b2185648c86de0c1b0ec37cba61eac0eb1c05e66450e71c8a68794464076b` | [2026-09-05T14-56-58.887Z](../build/smoke/neoforge-1.21.9/runs/2026-09-05T14-56-58.887Z/result.json) |
| neoforge-1.21.10 | `30ffbf6d6688691b9fa1d8b204f9d81e71cbebc8ef73ab0e8c99b0808bb3943b` | [2026-09-05T14-56-58.898Z](../build/smoke/neoforge-1.21.10/runs/2026-09-05T14-56-58.898Z/result.json) |
| neoforge-1.21.11 | `e9c60726050793743b3c743ece52849a7a9aa8c840d6b4a869bb7766b9fa3694` | [2026-09-05T14-59-52.435Z](../build/smoke/neoforge-1.21.11/runs/2026-09-05T14-59-52.435Z/result.json) |
| neoforge-26.1 | `ba95a3563850ee9fc41bad081f8ddba026dd09e5fd79b064d6c1e85d13a8e307` | [2026-09-05T14-59-52.447Z](../build/smoke/neoforge-26.1/runs/2026-09-05T14-59-52.447Z/result.json) |
| neoforge-26.1.1 | `3343a96df7845071c2548930448cfc76601a7f4021868c48a5ce1509f008a61b` | [2026-09-05T15-02-31.707Z](../build/smoke/neoforge-26.1.1/runs/2026-09-05T15-02-31.707Z/result.json) |
| neoforge-26.1.2 | `bf45e3af0c8d4386ebf05af8e6ef2b975400b373858dd6e59e933179a5d6f29a` | [2026-09-05T15-02-31.713Z](../build/smoke/neoforge-26.1.2/runs/2026-09-05T15-02-31.713Z/result.json) |
| neoforge-26.2 | `25006a1dd30a3738bf20c1ef259eaa190e5f2e7b7a775c735de8129ebfdbf0ac` | [2026-09-05T15-04-55.265Z](../build/smoke/neoforge-26.2/runs/2026-09-05T15-04-55.265Z/result.json) |

每目标命令日志均为 `build/verification-2.4.0/<target>.build.log` 和 `<target>.smoke.log`。各 run 均保留 `archive.log`、`metadata.log`、`java.log`、`server.log`、`result.json` 和 evidence JAR；8 个 pass 另有 `metrics.prom`、`metrics-gc.prom`、`metrics-off.prom`、`metrics-on.prom`、`gc-command.log`。1.21.7 未到指标阶段，不存在本轮 GC/reload 成功证据。

安装器 URL 统一为 `https://maven.neoforged.net/releases/net/neoforged/neoforge/<完整 pin>/neoforge-<完整 pin>-installer.jar`，完整 URL 和安装器 hash 均保存在本轮 result。复算安装器文件、marker、result 的一致 SHA-256 如下：

| 目标 | 安装器 SHA-256 |
| --- | --- |
| neoforge-1.21.7 | `1ceecf4fad699ec5ff1f02dbfd9b08b49069ac158adb1f1b9133f9db524f0fe1` |
| neoforge-1.21.8 | `8771de3b3df9d5382103245dcdcf6cd6ebe84a8c3b26a2b21d43153613ff191b` |
| neoforge-1.21.9 | `fde025c65f042a39308e5313b6023db9f17f3d77c35a27c66d9065115759a78e` |
| neoforge-1.21.10 | `6adb1f063358b22b050834323a4f68df47c93d082bc49a8a0a97aec22b789427` |
| neoforge-1.21.11 | `e54350cc68d7dec6cb0523a0597a6a2fa664c1acd878b456af4564ee126da00a` |
| neoforge-26.1 | `8fba9309b78ffb14a3791ed64a42b28a4bc924bb38942046949d8b0c7ebd6cc0` |
| neoforge-26.1.1 | `210855229fb30c2378e3734902c1d07ff62ed97ff55baac21e57f42594b7c063` |
| neoforge-26.1.2 | `9d60af4f7820ab9483ed461837a1a6b8bd179e5ef3b087d2bf6653859fd37390` |
| neoforge-26.2 | `c6643faf94de69e3b504eb55254e0e3d02ad4b19feb1c388370517427af3f1a1` |

## 1.21.7 失败记录

[本轮 server.log](../build/smoke/neoforge-1.21.7/runs/2026-09-05T14-54-13.505Z/server.log) 第 40 行开始：

```text
com.electronwill.nightconfig.core.io.WritingException:
Failed to write (REPLACE_ATOMIC) the config to: ./smoke-world/serverconfig/neoforge-server.toml
Caused by: java.nio.file.NoSuchFileException:
./smoke-world/serverconfig/./smoke-world/serverconfig/neoforge-server.new.tmp.toml
```

第 55 行明确显示重复相对路径；栈经过 NightConfig **3.8.2**、FML **9.0.14** 的 `ConfigTracker.writeConfig` 与 NeoForge **21.7.25-beta** 的 `ServerLifecycleHooks.handleServerAboutToStart`。后续 `Exception stopping the server` 是世界尚未初始化完毕时的 NPE，不能计为正常 stop 0。

本轮 smoke 从 `2026-09-05T14:54:13.505Z` 至 `14:55:07.888Z`，命令退出 **1**，result 为 `failed`，错误为 `Server exited while waiting for server Done`；checks 只有 `installed=true`。没有 Done、指标、GC、reload 或 gracefulStop 成功证据。脚本在这一早期退出路径不写服务端 exit 字段，因此不推断具体服务端退出码，也不把错误日志中的 `Stopping server` 当作停服验收。

这是与已知 1.21.5/1.21.6 相同的日志特征；本轮未触碰那两个目标或开展替换依赖、修改 harness、补齐重复目录等诊断实验。保留失败后继续并完成其余 8 个目标。

## 告警与限制

- 8 个 pass 均有 SLF4J 无 provider / NOP logger 告警，未掩盖或删除。
- 1.21.9 的 [server.log](../build/smoke/neoforge-1.21.9/runs/2026-09-05T14-56-58.887Z/server.log) 第 1 行记录 `ClassNotFoundException: net.neoforged.fml.log.MLClassLoaderContextSelector`，随后回退默认 ContextSelector；属于加载器日志类，不是 exporter 类。该 run 仍完整通过。
- 1.21.11 与全部 26 系列本轮均出现 DebugFile appender 异常，异常链为 `io.netty.channel.kqueue.Native` 无法初始化，根因文本 `Only supported on OSX/BSD`。1.21.11 的本轮 server.log 第 45/90 行、26.1/26.1.1/26.1.2 第 52/96 行、26.2 第 51/95 行可核对。它们仍完成 Done、指标、GC、重载、stop 0，不能据此宣称日志完全无错误。
- 9 份本轮 server.log 未检出 exporter `ClassNotFoundException` / `NoClassDefFoundError`，也未检出 `Missing metadata`、`Missing data pack`、`pack.mcmeta` 缺失相关文本。1.21.7 的结论仅覆盖 Done 前路径，不证明尚未触达的 exporter 异步 GC 行为正常。
- 仅验证隔离的 installed-server smoke。默认回环地址、低视距、临时世界、`sync-chunk-writes=false`；不覆盖真实整合包、多模组冲突、真实玩家负载、长时间稳定性、生产世界持久化或同步磁盘停机耗时。

## 清理与文件边界

2026-09-05T15:06:37Z 独立 TCP 探测，以下 **18 个端口全部 ECONNREFUSED**；同时用 `ss -ltnp` 确认无这些端口监听。9 个目标的 `build/smoke/<target>/lock` 均不存在。

| 目标 | game / metrics | Done / 指标 | reload off/on | stop 退出 0 | closed / lock |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.21.7 | 41311 / 33763 | 未到达 | 未到达 | **未通过，exit 未记录** | 独立确认关闭 / 无锁 |
| neoforge-1.21.8 | 43917 / 38393 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-1.21.9 | 41183 / 43065 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-1.21.10 | 35907 / 40233 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-1.21.11 | 39391 / 42593 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-26.1 | 41435 / 39105 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-26.1.1 | 39011 / 36603 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-26.1.2 | 43665 / 35469 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |
| neoforge-26.2 | 43375 / 35347 | 通过 | 通过 / 通过 | 是 | result + 独立确认 / 无锁 |

本轮没有 stop 等待超时后强杀却算 pass 的情况。8 个 pass 均由 result 证明服务端退出 0；1.21.7 已在 Done 前退出，保持 failed。脚本 finally 完成自身清理；结束时按 `/proc` 的 cwd/命令行复核，无本组 build/smoke/安装器/服务端残留，也无 Gradle wrapper/daemon 残留，无需额外人工强杀或删除锁。未停止其它目标或其它服务。

执行前与结束后，按 `git ls-files -z` 顺序对每个 tracked 路径及文件字节累计 SHA-256，均为 `fa0560a122c51d84a1150a48faee5d9ab992aac9dbe03548a6d8d4a1f58bc165`。因此本轮没有更改执行前已有的 tracked 内容；现有脏工作区未回滚。报告是唯一新增的仓库文档，构建产物、命令日志、临时服务器与证据留在 build 下。
