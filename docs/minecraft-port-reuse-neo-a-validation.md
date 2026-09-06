# Minecraft 端口复用 2.5.0：Neo-A 最终验证

## 最终结论：生命周期修复后复验

2026-09-06 UTC，Neo-A10 在共享生命周期两处关闭改为 eventloop 排队执行后，重新完成 **10 次 full build、10 次 reuse smoke、2 次 default smoke**。实服新证据时间为 **12:44:03 至 12:58:28 UTC**。没有重试，没有改动生产修复、阈值、矩阵或 smoke 脚本，没有 commit / push，也没有操作真实服务器。

- **构建 10/10 通过**：每目标实际执行 `:transport-netty:compileJava`、`:transport-netty:test`、`:platform:shadowJar` 和 `:platform:verifyArchive`。每目标 Netty 32 项（Embedded 25、loopback 7）、core 29 项、Jetty 14 项，失败 / 错误 / 跳过均 0；platform 测试为 `NO-SOURCE`。
- **reuse 8/10 完整通过，2/10 仍为 `failed`**：1.21 / 1.21.2 所有停机前运行检查完成，唯一失败为原已知 NightConfig graceful-stop 超时，不能称 10/10 完整通过。其余八版均 stop 0。
- **default 2/2 通过且 stop 0**：1.20.2、1.21.1，实际命令省略 `--reuse-minecraft-port`，不是复用旧结果。
- **12/12 四方 SHA 相等**：current JAR = installed JAR = 当轮 evidence JAR = `result.jarSha256`；10 个目标的新 JAR SHA 均不同于历史阶段。下表 SHA 和固定 paths 才是此次修复后的最终证据。
- **12 轮完整 `server.log` / `debug.log` 扫描未发现 NPE、NoSuchMethod、类加载 / 链接或 AT 错误**。12 份 evidence JAR 无原始 `io/netty/` 类，只有 258 个私有 HTTP codec 类，包含私有 `HttpServerCodec`，无私有 Netty 核心 / RTSP / SPDY 类；AT 与编译输入一致。
- **清理完成**：本组 24 个不同 game / configured-metrics 端口全部 `ECONNREFUSED`，10 个 smoke 排他 lock 不存在，无本组残留进程或活动内核锁。失败轮仅证明强杀清理后端口关闭，不追认为正常停机成功。

修复背景由父任务提供：Embedded 生命周期回归先红后绿，Forge 1.16.5 / 1.18 各 10000 次连接与重载交叠复验 0 NPE；**本组没有重做这两个 Forge 压测，不将其计入 Neo-A 实服覆盖**。本组复核源码和新 JAR 字节码，确认 `ParentHandler$1.initChannel` 在旧 run 关闭时调用 `eventLoop().execute`，`Sniffer.handlerAdded` 在 `track` 失败时调用 `ctx.executor().execute`，close 位于排队 lambda，避免注册 / MC active 之前同步触发 inactive。10 个 JAR 的这两个类分别具有相同字节哈希，详见[字节码](../build/verification-2.5.0-final/neo-a-lifecycle-bytecode.log)与[一致性审计](../build/verification-2.5.0-final/neo-a-evidence-integrity.json)。强化后的 `acceptedButNotRegisteredChildIsClosedIfEndpointStopsBeforeInitialization` 在本组每次构建重新执行并通过，测试明确断言 `active` 先于 `inactive`；不将这一用例描述为对两个竞态分支各自新增了确定性红绿证明。

### 最终命令与构建

工作目录 `/root/dev/mc`，JDK 环境与历史文档相同，工具入口使用等价绝对路径。每个 build 指定目标的 matrix Java 和 `--max-workers=2`；build / smoke 外层工具 timeout 均为 **650 秒**，smoke 内层为 **600 秒**。仅使用 `multi_tool_use.parallel` 两两并发，本组最多两台测试服务器 JVM。每批构建通过归档检查后才启动该批 smoke；没有与本组另批叠加。全部复用匹配 installer URL 的已安装 scratch，未下载 / 重装 / 清缓存。

```sh
env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node /root/dev/mc/forge-exporter/tools/build.mjs -Ptarget=<target> -PcoreTestJavaVersion=<matrixjava> build --max-workers=2 > /root/dev/mc/forge-exporter/build/verification-2.5.0-final/<target>.build.log 2>&1

env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node /root/dev/mc/forge-exporter/tools/smoke-server.mjs --target <target> --reuse-minecraft-port --skip-install --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 > /root/dev/mc/forge-exporter/build/verification-2.5.0-final/<target>.reuse.log 2>&1
```

default 两轮使用第二条命令，**移除 `--reuse-minecraft-port`**，输出改为 `<target>.default.log`。J17 实际为 `/usr/lib/jvm/java-17-openjdk/bin/java`、17.0.20.1+1；J21 为 `/usr/lib/jvm/java-21-openjdk/bin/java`、21.0.12.1+1，各轮 `java.log` / `result.launch[0]` 已核实。Gradle 为 8.13；8 / 16 / 25 仅传入环境，不是本组游戏 JDK。

| 目标 | NeoForge pin / 通道 | 插件 | matrix Java / actualJDK | 新 full build / archive / Netty | 新构建日志 |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | 20.2.93 / stable | NeoGradle | 17 / J17 | 1m 17s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.20.2.build.log) |
| neoforge-1.20.3 | 20.3.8-beta / **beta** | NeoGradle | 17 / J17 | 1m 18s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.20.3.build.log) |
| neoforge-1.20.4 | 20.4.251 / stable | ModDev | 17 / J17 | 44s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.20.4.build.log) |
| neoforge-1.20.5 | 20.5.21-beta / **beta** | NeoGradle | 21 / J21 | 48s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.20.5.build.log) |
| neoforge-1.20.6 | 20.6.141 / stable | ModDev | 21 / J21 | 58s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.20.6.build.log) |
| neoforge-1.21 | 21.0.167 / stable | ModDev | 21 / J21 | 57s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.21.build.log) |
| neoforge-1.21.1 | 21.1.249 / stable | ModDev | 21 / J21 | 36s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.21.1.build.log) |
| neoforge-1.21.2 | 21.2.1-beta / **beta** | ModDev | 21 / J21 | 37s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.21.2.build.log) |
| neoforge-1.21.3 | 21.3.97 / stable | ModDev | 21 / J21 | 37s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.21.3.build.log) |
| neoforge-1.21.4 | 21.4.157 / stable | ModDev | 21 / J21 | 37s / 通过 / 32 | [build](../build/verification-2.5.0-final/neoforge-1.21.4.build.log) |

[新构建审计](../build/verification-2.5.0-final/neo-a-build-audit.json)固定 build 日志哈希、测试 XML 路径 / 时间戳 / 哈希 / 用例列表、归档 AT / 类字节哈希。32 项是每目标同一套测试，不是 320 个不同用例；测试报告在 `build/<target>/shared/transport-netty/reports/tests/test/index.html`。AT SHA-256 为 `f78dacf6b9cfcc43a735f9925a5ea57b05f0f3c7ed1b45bc9229ea19b1851f86`，对应 `adapters/access/neoforge.cfg`；基础 class major 上限分别为 61 / 65。

### 最终运行矩阵

10 轮 shared 均完成：9 个阶段 / 形式的 Status/Pong（含 fragmented handshake）、7 次配置独立 metrics 端口不监听检查、分片 `GET ` 返回 200、404 / 405、`G` / 空连接由服务端主动关闭、游戏 / JVM 指标与公共标签、有限前进的 tick、显式 GC 计数增长、entities off/on、shared → dedicated → shared → disabled → restored。default 两轮完成 Status/Pong、指标、标签、tick、GC、entities reload 和 stop，不冒称执行 shared 专属输入或模式切换。

| 目标 | 模式 | GC 前→后 | G / 空连接关闭 ms（四舍五入） | game / 配置 metrics 端口 | 原始结果 / 正常退出 | 新命令日志 |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | shared | 1→2 | 5007 / 5001 | 34351 / 44617 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.20.2.reuse.log) |
| neoforge-1.20.3 | shared | 2→3 | 5006 / 5001 | 37065 / 36883 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.20.3.reuse.log) |
| neoforge-1.20.4 | shared | 3→4 | 5001 / 5002 | 36107 / 43935 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.20.4.reuse.log) |
| neoforge-1.20.5 | shared | 1→2 | 5002 / 5001 | 40961 / 37385 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.20.5.reuse.log) |
| neoforge-1.20.6 | shared | 1→2 | 5011 / 5007 | 39683 / 33829 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.20.6.reuse.log) |
| neoforge-1.21 | shared | 0→1 | 5009 / 5009 | 33393 / 38997 | **failed / stop 超时** | [reuse](../build/verification-2.5.0-final/neoforge-1.21.reuse.log) |
| neoforge-1.21.1 | shared | 1→2 | 5001 / 5001 | 40315 / 39601 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.21.1.reuse.log) |
| neoforge-1.21.2 | shared | 0→1 | 5002 / 5001 | 33897 / 33849 | **failed / stop 超时** | [reuse](../build/verification-2.5.0-final/neoforge-1.21.2.reuse.log) |
| neoforge-1.21.3 | shared | 0→1 | 5003 / 5008 | 45613 / 42697 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.21.3.reuse.log) |
| neoforge-1.21.4 | shared | 1→2 | 5002 / 5007 | 36345 / 42397 | verified / 0 | [reuse](../build/verification-2.5.0-final/neoforge-1.21.4.reuse.log) |
| neoforge-1.20.2 | default | 0→3 | 不适用 | 41837 / 36689 | verified / 0 | [default](../build/verification-2.5.0-final/neoforge-1.20.2.default.log) |
| neoforge-1.21.1 | default | 1→2 | 不适用 | 39139 / 43277 | verified / 0 | [default](../build/verification-2.5.0-final/neoforge-1.21.1.default.log) |

### 最终 SHA 与固定 paths

统一文件名 `forgeexporter-2.5.0-<target>.jar`：current 在 `build/<target>/libs/`；installed 在 `build/smoke/<target>/server/mods/`；evidence 在下方固定 runs 目录。下表是 **JAR SHA-256**，不是 Git commit SHA。工作树含父任务未提交改动，HEAD `a53686e7f97f93861cfb693522eef401379f02d4` 不能代表构建字节，必须使用 JAR SHA 与审计源码基线绑定。

| 目标 | 新 current = installed = evidence = result.jarSha256 |
| --- | --- |
| neoforge-1.20.2 | `7ed3b70c6159909f026b1f6488a209e4528f4b58f6c7a6f56b6166ce0ee4e391` |
| neoforge-1.20.3 | `99a27f0852a54cf899da4100a49319220f9a69947a860516ebf4781fb7e99d9f` |
| neoforge-1.20.4 | `60a09edfe665345faf11454b5377c9e13bf88aa8b53a54710c6a017cf476fed6` |
| neoforge-1.20.5 | `e5b4781310148683ed7f2fec765bbb840832abee143d4ca16742be9618c0ec55` |
| neoforge-1.20.6 | `572d4e2be31876b3b2da4aa6791f44ca264f978bce8bd268bfbfe31ad648024c` |
| neoforge-1.21 | `3c8ef0b4880bba5fc04eabf65e9a73cd744a74851d20c6302b5233bfb0b8278d` |
| neoforge-1.21.1 | `3ace3df02f260d5902064a2c21fd9330ae00d1f9388c9db0b9d95328ef55f2b7` |
| neoforge-1.21.2 | `f327674d1a34f997cd290997d12e5d9f299eb82ff294eda43ead3332a407cde9` |
| neoforge-1.21.3 | `1117d46e45118c0a5d06ca27595d93dcf4a1722b3a02ca60a499106e0276ccd2` |
| neoforge-1.21.4 | `449c07e83e43031aad0daf44d8d789856d6b1b9df50720f184c884f48f26275f` |

每行链接直接指向本轮 `result.json`，不使用 latest；父目录即 evidence 路径。default 与 reuse 分别比对，12 份命令日志与各自 result 文件字节完全一致，原始 result 未改写。

| 目标 | 模式 | 新固定 result.json | result.json 文件 SHA-256 |
| --- | --- | --- | --- |
| neoforge-1.20.2 | shared | [12-44-03.583Z](../build/smoke/neoforge-1.20.2/runs/2026-09-06T12-44-03.583Z/result.json) | `bdddfc6597e5d530c7d50dec466c3e06059a4cf5ff45b1934d7d3aa465321324` |
| neoforge-1.20.3 | shared | [12-44-03.589Z](../build/smoke/neoforge-1.20.3/runs/2026-09-06T12-44-03.589Z/result.json) | `5aede9bfd89951066350abac0fe4a1df745884e2b1967439950b98bcb78b9b50` |
| neoforge-1.20.4 | shared | [12-46-43.184Z](../build/smoke/neoforge-1.20.4/runs/2026-09-06T12-46-43.184Z/result.json) | `e55725dae214398b7b928390c503298ae0be5a5ac933319bdaa78f59d917d53d` |
| neoforge-1.20.5 | shared | [12-46-43.191Z](../build/smoke/neoforge-1.20.5/runs/2026-09-06T12-46-43.191Z/result.json) | `a82fa1c9d0a4c3355205d7861f655d7750cc0d86b70b97318737c3fedba6c6cb` |
| neoforge-1.20.6 | shared | [12-49-35.391Z](../build/smoke/neoforge-1.20.6/runs/2026-09-06T12-49-35.391Z/result.json) | `debb7af018e3ceecdb427be2add88ddc34e20470810cb8f89a3006b1f0eea9fc` |
| neoforge-1.21 | shared | [12-49-35.412Z](../build/smoke/neoforge-1.21/runs/2026-09-06T12-49-35.412Z/result.json) | `2de2203731d6361d72b360f3faa417f60b5dedd180f5636d9569b9a401fdc45c` |
| neoforge-1.21.1 | shared | [12-52-59.592Z](../build/smoke/neoforge-1.21.1/runs/2026-09-06T12-52-59.592Z/result.json) | `9f9c37b19ba804d3da8959657766f23e6da3e96ecbd6011c62c8909d5871bc11` |
| neoforge-1.21.2 | shared | [12-52-59.620Z](../build/smoke/neoforge-1.21.2/runs/2026-09-06T12-52-59.620Z/result.json) | `1da8e158d61abc88c44462948d7d878e49216df1cddb5538d59e1a76e9b7af0f` |
| neoforge-1.21.3 | shared | [12-56-35.145Z](../build/smoke/neoforge-1.21.3/runs/2026-09-06T12-56-35.145Z/result.json) | `b6a678e583f254cffc339dac33b72c6f3d525dd21f0ab7d5024a4bdb6f6e43a7` |
| neoforge-1.21.4 | shared | [12-56-35.160Z](../build/smoke/neoforge-1.21.4/runs/2026-09-06T12-56-35.160Z/result.json) | `cdd7a8e1286cbd44712f777c2c1e765332b09ed56f340e45d4484736eeb252db` |
| neoforge-1.20.2 | default | [12-58-00.617Z](../build/smoke/neoforge-1.20.2/runs/2026-09-06T12-58-00.617Z/result.json) | `a2a0b956a50603bd2444932fda246110fefb61eeb52d7b7a5fbb6173d5693e7e` |
| neoforge-1.21.1 | default | [12-58-00.622Z](../build/smoke/neoforge-1.21.1/runs/2026-09-06T12-58-00.622Z/result.json) | `ab222ffb2a391f156f46936d81483adfda176afebf135c4da17f63302722dea3` |

[新运行审计](../build/verification-2.5.0-final/neo-a-runtime-audit.json)逐轮保存四方 SHA / 完整 paths、所有 checks、实际 JDK / launch、每个 evidence 文件哈希、完整日志扫描及清理结果。

### 最终受限项、扫描与边界

1.21 / 1.21.2 均为 `Error: Timeout waiting for graceful stop`，正常停机预算仍是 45 秒，`reloadError` 不存在，`timedOut=false`、`interrupted=false`。1.21 [新 server.log](../build/smoke/neoforge-1.21/runs/2026-09-06T12-49-35.412Z/server.log)第 57 行保存全部维度，第 324 行 `DestroyJavaVM`，第 486 行非 daemon `pool-5-thread-1`，第 495 行等待 `DelayedWorkQueue.take`；1.21.2 [新 server.log](../build/smoke/neoforge-1.21.2/runs/2026-09-06T12-52-59.620Z/server.log)对应第 65 / 323 / 473 / 482 行。实际 NightConfig 3.8.0 core JAR 均为 `82de286396fbc640205a7eebe1e4a05a7e56f7915e6ee207680cbf3bd12cbc5c`，与[既有停机诊断](shutdown-expansion-diagnosis.md)一致。本轮没有重做空 mods / JFR 归属实验，不仅凭线程名断言根因；症状与库字节均符合允许的已知受限项。

失败轮 harness 分别清理自有 PID **1323937 / 1334131**，`forcedPids` 非空，`remainingOwnedProcesses=0`、`completed=true`。两份 result 没有正常 `exit`、`gracefulStop` 或 `portsClosed` 成功字段，未补填。其余 10 轮正常 stop 0、`forcedPids=[]`。最终 `/proc` 检查无本组 scratch / target 进程，`lslocks --json` 无本组活动锁，保留世界 `session.lock` 文件，不删除锁或干预其它组 / 生产进程。

独立扫描覆盖全部 24 份 server/debug 日志，包括两轮失败转储，不依赖 harness 仅针对 exporter `ClassNotFoundException` 的检查。扫描项含 `NullPointerException` / `NPE`、`NoSuchMethod`、`ClassNotFoundException`、`NoClassDefFoundError`、`IllegalAccessError`、`NoSuchFieldError`、`VerifyError`、`LinkageError`、`ClassCastException`、`IncompatibleClassChangeError`、`ExceptionInInitializerError`、`UnsatisfiedLinkError` 和 AT 错误，均无实际错误命中。初步宽泛 AT 正则曾命中 DEBUG 依赖列表中的 `accesstransformers` 与 `failureaccess/error_prone` 路径，人工复核为误报；最终采用错误词边界，审计保留宽正则原始命中，不删日志。既有 SLF4J NOP、早期版本 pack metadata / data pack 提示仍保留，不宣称日志零告警。

[开始基线](../build/verification-2.5.0-final/neo-a-baseline.json)与最终审计确认：真实 `run/` 的 38 个普通文件哈希一致且无新增文件；生命周期源码 / 测试无变化。本组只编辑本文，其他输出仅为 ignored `build/` 下新日志 / 运行证据 / 审计报告。并行工作期间观察到 76 个 tracked 文件中仅 `README.md` 相对基线发生变化（**非本组写入，未回退**），其余 75 个 tracked 文件字节一致；不把全局工作树声称为完全未变化。

旧 10 份 build 日志、12 份 smoke 命令日志和 12 个固定 runs 内 164 个证据文件已对照旧审计哈希确认不变。旧 `build/<target>/shared/` 测试 XML 是可变构建输出，现已由新 build 更新，不能把其现值当旧轮 XML；旧审计保留旧 XML 哈希，新审计绑定新 XML。所有证据在 ignored `build/` 下，交付归档应保留相应固定 runs 和报告。

覆盖仍限安装服服务列表 Status/Ping、分片协议与 exporter 工作流；未做真实认证 Login、玩家玩法、多 mod 整合、公网或生产压力 / 持久化验收。父任务告知 production 稳定，本组未为此接触真实 `run/` 或另行启动生产检查。

## 历史阶段：修复前结论（非最终 SHA）

> 以下全部为共享生命周期两处关闭修复前的历史记录，表中 SHA、端口和固定 runs 只证明当时结果，不代表当前 JAR。保留历史文字中的“本轮 / current / 最终”用于追溯，但均指历史阶段；最终结论仅以上方修复后章节为准。

2026-09-06 UTC，在当前工作区验证 `2.5.0`，范围严格限定为 NeoForge 1.20.2、1.20.3、1.20.4、1.20.5、1.20.6、1.21、1.21.1、1.21.2、1.21.3、1.21.4，共 10 个目标。

- **10/10 完整 build 与实际执行的 `verifyArchive` 通过。** 每目标 32 项 Netty 测试通过，失败、错误、跳过均为 0。
- **共享模式 8/10 完整通过，2/10 受限且原始状态仍为 `failed`。** 1.21 / 1.21.2 的运行检查全部完成，但正常 stop 超时，现场符合已有 NightConfig 3.8.0 配置重载后非 daemon 调度线程阻止 JVM 自然退出的问题。不能宣称 10/10 smoke 成功。
- **额外默认独立模式 2/2 通过**：1.20.2、1.21.1，命令确实省略 reuse flag，各自新增一轮证据。
- 没有发现其它确定性新回归；10 次 build、12 次 smoke 均只执行一轮，没有重试，没有使用一次网络重试额度。
- 12 轮均核实 current JAR、installed JAR、当轮 evidence JAR 与 `result.jarSha256` 一致。所有 `server.log` / `debug.log` 未发现 exporter 相关类加载错误或 AT 错误。
- 只新增本文；没有修改生产源码、脚本、矩阵或其他 tracked 文件，没有清缓存、操作真实服务器、commit 或 push。

## 历史阶段：命令与隔离

工作目录为 `/root/dev/mc`。每批最多两个目标，目标并发仅使用 `multi_tool_use.parallel`；每个 build / smoke 的外层工具 timeout 均为 **650 秒**。每批 build 结束后读取日志，确认 `> Task :platform:verifyArchive`、`Verified installable archive` 与 `BUILD SUCCESSFUL`，才执行该批 smoke。

每个目标实际执行以下命令，`<matrixjava>` 为下表的 17 或 21：

```sh
env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node forge-exporter/tools/build.mjs -Ptarget=<target> -PcoreTestJavaVersion=<matrixjava> build --max-workers=2

env CI=true JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 node forge-exporter/tools/smoke-server.mjs --target <target> --reuse-minecraft-port --skip-install --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
```

stdout / stderr 合并保存为仓库下 `build/verification-2.5.0/<target>.build.log` 与 `<target>.reuse.log`。最后对 1.20.2、1.21.1 使用完全相同环境执行第二条命令，但**移除 `--reuse-minecraft-port`**，分别保存 `<target>.default.log`。没有省略 GC、重载或正常停机检查。

10 个目标已有与当前 installer URL 完全匹配的 `.smoke-installed.json`，因此全部 `--skip-install`，未重新安装或下载。Gradle 运行器为 8.13 / JDK 21；共享输出与测试 XML 位于 `build/<target>/shared/`，platform 工作目录位于 `build/<target>/work/`，没有使用别组编译输出冒充本组 build。正常复用已有 Gradle / NeoForm 缓存，不声称是清缓存构建。

实际游戏 JDK 由每轮 `java.log` 与 `result.launch[0]` 核实：

- **J17**：`/usr/lib/jvm/java-17-openjdk/bin/java`，OpenJDK **17.0.20.1+1**。
- **J21**：`/usr/lib/jvm/java-21-openjdk/bin/java`，OpenJDK **21.0.12.1+1**。
- JDK 8、16、25 仅按要求传入环境，不是本组游戏运行 JDK。

## 历史阶段：构建矩阵

每行 Netty 为同一套 32 个用例，不是 320 个不同测试。每目标均实际执行 `:transport-netty:test`，XML 分别为 25 个 EmbeddedChannel 用例、7 个 loopback 用例；另有 core 29 项、Jetty 14 项，全部无失败、错误或跳过。platform 测试仍为 `NO-SOURCE`，实服行为覆盖来自后面的 smoke。

| 目标 | 完整 NeoForge pin | 通道 | 插件 | matrix Java / actualJDK | build 耗时 | build / archive / Netty | 构建日志 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | 20.2.93 | stable | NeoGradle | 17 / J17 | 1m 9s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.20.2.build.log) |
| neoforge-1.20.3 | 20.3.8-beta | **beta** | NeoGradle | 17 / J17 | 1m 1s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.20.3.build.log) |
| neoforge-1.20.4 | 20.4.251 | stable | ModDev | 17 / J17 | 50s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.20.4.build.log) |
| neoforge-1.20.5 | 20.5.21-beta | **beta** | NeoGradle | 21 / J21 | 53s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.20.5.build.log) |
| neoforge-1.20.6 | 20.6.141 | stable | ModDev | 21 / J21 | 56s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.20.6.build.log) |
| neoforge-1.21 | 21.0.167 | stable | ModDev | 21 / J21 | 46s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.21.build.log) |
| neoforge-1.21.1 | 21.1.249 | stable | ModDev | 21 / J21 | 34s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.21.1.build.log) |
| neoforge-1.21.2 | 21.2.1-beta | **beta** | ModDev | 21 / J21 | 34s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.21.2.build.log) |
| neoforge-1.21.3 | 21.3.97 | stable | ModDev | 21 / J21 | 36s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.21.3.build.log) |
| neoforge-1.21.4 | 21.4.157 | stable | ModDev | 21 / J21 | 37s | 通过 / 通过 / 32 | [build](../build/verification-2.5.0/neoforge-1.21.4.build.log) |

Beta 共 3 个，固定上述 pin，没有临时升级依赖。[构建审计 JSON](../build/verification-2.5.0/neo-a-build-audit.json) 保存各目标 build 日志哈希、测试 XML 路径、时间戳、计数及 SHA-256；测试报告路径为 `build/<target>/shared/transport-netty/reports/tests/test/index.html`。

源码复核与 32 项测试共同覆盖：quota 只计算已识别 HTTP，不计 pending / Minecraft；64 个 HTTP 占满不拒绝下一条游戏连接；ASCII method token 上限 32 字节；首包进度不延长绝对期限；start 对阻塞 parent eventloop 有界等待，超时或中断后迟到安装回滚。该类压力、竞态及 32 字节边界结论来自单元 / loopback 测试，不能说每台安装服都额外做了全部压力用例。

`verifyArchive` 检查元数据、版本、字节码、AT 与编译输入一致以及依赖重定位。额外枚举 12 份 evidence JAR：每份恰有 **258 个** `live/noumifuurinn/lib/io/netty/handler/codec/http/` 类，包含私有 `HttpServerCodec`；没有原始 `io/netty/` 类，也没有其它 Netty 核心或 RTSP / SPDY 类。HTTP codec 为父任务既有单独 shade/private 实现，本组未修改打包方式。

## 历史阶段：实服检查

所有 10 轮共享模式均通过以下运行检查，包括最终受限的两轮：

- Done 后初始 Status/Pong 有界就绪等待，harness 初始预算 30 秒；验证服务列表版本及 Pong。正常 Status/Pong 在 scrape 前、传输检查后、reload off/on、dedicated、shared restored、disabled、restored 各阶段通过，另有 fragmented Minecraft handshake。
- shared 阶段配置独立 metrics port 不监听，7 个对应阶段均明确检查；fragmented HTTP 将 `GET ` 前四字节逐字节发送，返回 200 且指标与标签正确。
- `GET /smoke-unknown-path` 返回 404，`POST /metrics` 返回 405；`G` 与空连接由服务端主动关闭，而非客户端兜底销毁。
- 游戏 / JVM 指标、公共标签、有限且前进的 tick 指标；`jcmd GC.run` 后 GC pause 计数实际增加。
- entities off/on 配置重载；模式真实切换 shared → dedicated → shared → disabled → restored，游戏 Status/Pong 持续可用。

八轮 shared 和两轮 default 额外通过 stop 退出 0、端口关闭。两轮受限 shared 未通过 stop，不能用 finally 强杀后的端口关闭替代该项。

| 目标 | 模式 | GC 前→后 | G / 空连接关闭 ms（四舍五入） | 游戏 / 配置 metrics 端口 | 原始结果 / 正常退出 | 命令日志 |
| --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | shared | 3→4 | 5003 / 5001 | 36055 / 46201 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.20.2.reuse.log) |
| neoforge-1.20.3 | shared | 3→4 | 5002 / 5001 | 35277 / 36765 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.20.3.reuse.log) |
| neoforge-1.20.4 | shared | 1→2 | 5023 / 5008 | 40671 / 42887 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.20.4.reuse.log) |
| neoforge-1.20.5 | shared | 0→1 | 5001 / 5001 | 33277 / 33071 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.20.5.reuse.log) |
| neoforge-1.20.6 | shared | 1→2 | 5009 / 5004 | 37689 / 41199 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.20.6.reuse.log) |
| neoforge-1.21 | shared | 0→1 | 5001 / 5001 | 42865 / 41719 | **failed / stop 超时** | [reuse](../build/verification-2.5.0/neoforge-1.21.reuse.log) |
| neoforge-1.21.1 | shared | 0→1 | 5001 / 5001 | 35579 / 38153 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.21.1.reuse.log) |
| neoforge-1.21.2 | shared | 0→1 | 5006 / 5002 | 44405 / 35551 | **failed / stop 超时** | [reuse](../build/verification-2.5.0/neoforge-1.21.2.reuse.log) |
| neoforge-1.21.3 | shared | 1→2 | 5001 / 5001 | 43045 / 42513 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.21.3.reuse.log) |
| neoforge-1.21.4 | shared | 0→1 | 5006 / 5001 | 45279 / 42481 | verified / 0 | [reuse](../build/verification-2.5.0/neoforge-1.21.4.reuse.log) |
| neoforge-1.20.2 | default | 0→2 | 不适用 | 42987 / 34283 | verified / 0 | [default](../build/verification-2.5.0/neoforge-1.20.2.default.log) |
| neoforge-1.21.1 | default | 0→1 | 不适用 | 39129 / 45457 | verified / 0 | [default](../build/verification-2.5.0/neoforge-1.21.1.default.log) |

shared 行访问游戏端口上的 metrics，表中第二个端口只是配置独立端口，不能冒充同时存在的独立监听；仅 dedicated 切换阶段使用该端口。default 两轮 `reuseMinecraftPort=false` 且 game / metrics 分离，检查 Status/Pong、指标、GC、entities 重载和 stop；没有把共享专用 fragment / 404 / 405 / idle / 模式切换检查标成 default 已执行。

## 历史阶段：每轮证据与旧 SHA

下表逐轮固定到 `result.json`，其父目录就是该轮 evidence 路径，**不使用 latest**。每轮包含 evidence JAR、`java.log`、`archive.log`、`metadata.log`、`server.log`、`debug.log`、`gc-command.log` 与各阶段 `.prom`。默认模式是在共享运行之后新增目录，没有覆盖共享轮证据。

| 目标 | 模式 | 固定证据 result.json | result.json 文件 SHA-256 |
| --- | --- | --- | --- |
| neoforge-1.20.2 | shared | [2026-09-06T11-40-27.016Z](../build/smoke/neoforge-1.20.2/runs/2026-09-06T11-40-27.016Z/result.json) | `d4f21f16cd1586505e240fe725bfd21eb749158b43aaabd928ecca48e8fe6110` |
| neoforge-1.20.3 | shared | [2026-09-06T11-40-27.025Z](../build/smoke/neoforge-1.20.3/runs/2026-09-06T11-40-27.025Z/result.json) | `6b1a6fbae146f855e8bfe1fe8dc92b6cfea658071df15e54b87115525adfc01d` |
| neoforge-1.20.4 | shared | [2026-09-06T11-43-58.534Z](../build/smoke/neoforge-1.20.4/runs/2026-09-06T11-43-58.534Z/result.json) | `ec815dabd3ebe6b3f9b244d26a6aa4ae5d2bc0ab97e2e3e848442529712b7063` |
| neoforge-1.20.5 | shared | [2026-09-06T11-43-58.556Z](../build/smoke/neoforge-1.20.5/runs/2026-09-06T11-43-58.556Z/result.json) | `57d28c634404f6b4c4158d0305bd2c853b3f182c26d1285fb24a9aeb0cc4cb35` |
| neoforge-1.20.6 | shared | [2026-09-06T11-47-38.558Z](../build/smoke/neoforge-1.20.6/runs/2026-09-06T11-47-38.558Z/result.json) | `a0aabc567562156ae4ae5c5c68683a13f080cc26050a08e7d17fed6977c78c83` |
| neoforge-1.21 | shared | [2026-09-06T11-47-38.565Z](../build/smoke/neoforge-1.21/runs/2026-09-06T11-47-38.565Z/result.json) | `cd61cc4cd0b543fc521b544bfd2f3def76d186dc2b9b110fb2be4d5123d716a0` |
| neoforge-1.21.1 | shared | [2026-09-06T11-51-09.731Z](../build/smoke/neoforge-1.21.1/runs/2026-09-06T11-51-09.731Z/result.json) | `c2783c90647158bb328fc577c39b7e90ef508fa867f50724bdfbbf16f98e87b4` |
| neoforge-1.21.2 | shared | [2026-09-06T11-51-09.747Z](../build/smoke/neoforge-1.21.2/runs/2026-09-06T11-51-09.747Z/result.json) | `14aef4217f63c915122c1f0d2114bef3b32dc3aa0d93c04db02713cdb5d222d4` |
| neoforge-1.21.3 | shared | [2026-09-06T11-54-34.801Z](../build/smoke/neoforge-1.21.3/runs/2026-09-06T11-54-34.801Z/result.json) | `d33588bf062a682fa2d926d276b6487fcdd4f6d3cb33190529424c99b48ca4c1` |
| neoforge-1.21.4 | shared | [2026-09-06T11-54-34.806Z](../build/smoke/neoforge-1.21.4/runs/2026-09-06T11-54-34.806Z/result.json) | `45c8c2212142bf3297998cc36bd2ca7ffab9a62f89542615db892b57f0eaf4c4` |
| neoforge-1.20.2 | default | [2026-09-06T11-56-34.721Z](../build/smoke/neoforge-1.20.2/runs/2026-09-06T11-56-34.721Z/result.json) | `fd013d5949a731fdfbcfeebc7aed98d526d61f5ad2a2a6ea14fb29323225b921` |
| neoforge-1.21.1 | default | [2026-09-06T11-56-34.754Z](../build/smoke/neoforge-1.21.1/runs/2026-09-06T11-56-34.754Z/result.json) | `0864efdec75378ec9988f29e381679cb26c153883e2a857cdc9dcf9497b32d50` |

下面是 **JAR SHA-256**，与上表 result 文件自身哈希不同。每行均已重新读字节核实 current / installed / evidence / `result.jarSha256` 四方相等；含 default 的两目标，两轮 evidence 和 result 都分别核实。统一文件名为 `forgeexporter-2.5.0-<target>.jar`：current 位于 `build/<target>/libs/`，installed 位于 `build/smoke/<target>/server/mods/`，evidence 位于上表对应 runs 目录。

| 目标 | current = installed = evidence = result.jarSha256 |
| --- | --- |
| neoforge-1.20.2 | `32576b09e6766f631fb0a44e5a0dc2dd93cff2170c71eb74b0d9788745b484ea` |
| neoforge-1.20.3 | `5ea42972603bf1cb90d6849d7484e237cce28a4d59dfcd2914fff0a0882cab80` |
| neoforge-1.20.4 | `f0580882fd94ce91f3ca3f1aa376b4b90cee3e6822740514e9b4479453a2ffd3` |
| neoforge-1.20.5 | `f9f626dadc57618d6e5a3a41b9c5c3ff380ce88cb3771d276d4f9397714e8be5` |
| neoforge-1.20.6 | `84cd2c46511c3d0798329c6451ee2f7d3ed6cac15982e3cab2aef8637ee9c680` |
| neoforge-1.21 | `c0fa9483aef09536c68bf3ac4269e3ee9623f4015116f340a68b110440ba74f0` |
| neoforge-1.21.1 | `89f4f90e6fbbd9b455bb884ab5c6f8856ed32b0d5631125e6b359e6285219fe9` |
| neoforge-1.21.2 | `c3af4b25e8331ef17deac64f0103862cc6f1408cffc7f52abef7c829cc6660ca` |
| neoforge-1.21.3 | `8758594f23637bc8f08df31e996fc276ceb87b93a4a4749bedba416894ee508b` |
| neoforge-1.21.4 | `37b584cc8cb3228bc7c90887bd2955085d0f94a111fe2adc705fbf1c8ff7174f` |

[运行审计 JSON](../build/verification-2.5.0/neo-a-runtime-audit.json) 保存 12 行实际 JDK、launch、全部 checks、四方哈希、result 文件哈希、每份 evidence 文件哈希、日志扫描以及清理审计。每轮命令日志与对应 `result.json` 字节完全一致。原始 result 未作任何改写。

## 历史阶段：已知受限项

1.21 与 1.21.2 均完成 shared 全部运行检查，`reloadError` 不存在；失败唯一原因均为 `Error: Timeout waiting for graceful stop`，正常停机预算维持 45 秒。总预算未超时，`timedOut=false`、`interrupted=false`。

- **1.21**：[本轮 server.log](../build/smoke/neoforge-1.21/runs/2026-09-06T11-47-38.565Z/server.log) 第 59 行已保存全部维度，第 60 行开始停机等待后的转储；第 335 行 `DestroyJavaVM`，第 485 行非 daemon `pool-5-thread-1`，第 494 行等待 `ScheduledThreadPoolExecutor$DelayedWorkQueue.take`。
- **1.21.2**：[本轮 server.log](../build/smoke/neoforge-1.21.2/runs/2026-09-06T11-51-09.747Z/server.log) 第 71 行已保存全部维度，第 320 行 `DestroyJavaVM`，第 488 行非 daemon `pool-5-thread-1`，第 497 行同一调度队列等待。
- 两版实际安装 `libraries/com/electronwill/night-config/core/3.8.0/core-3.8.0.jar` 均重新核实为 `82de286396fbc640205a7eebe1e4a05a7e56f7915e6ee207680cbf3bd12cbc5c`，与[既有停机诊断](shutdown-expansion-diagnosis.md)一致。此前 2.4 的空 mods 对照与 JFR 已证明相同配置监听器问题不需要 exporter；本轮没有重复空 mods / JFR 实验，不把线程名本身当作新的归属证明。

本轮症状和实际库字节与已知问题一致，因此按要求继续其它目标，未扩大阈值、禁用 reload、替换依赖或添加退出补丁。harness 最终仅强杀其自有进程组：1.21 PID **1208288**，1.21.2 PID **1219369**。两行 `exit` 均未取得正常返回值，`forcedPids` 明确非空；这是失败清理，**不是 stop 0**。失败 result 不包含 `gracefulStop` / `portsClosed` 成功字段，本文也没有回填。

## 历史阶段：日志、清理与边界

12 轮完整扫描 `server.log` / `debug.log`：未发现 `ClassNotFoundException`、`NoClassDefFoundError`、`IllegalAccessError`、`NoSuchMethodError`、`NoSuchFieldError`、`VerifyError`、`LinkageError` 或 AT 失败；包括两份 stop 超时转储。不能只依靠成功轮 harness 的单一类加载检查，受限轮也进行了独立扫描。

保留非致命信息，不宣称日志完全无告警：所有轮有 SLF4J 无 provider / NOP 提示；1.20.2（两轮）、1.20.3 有 exporter pack metadata / data pack 提示，1.20.5 有 exporter 与 NeoForge missing data pack 提示；还有既有 loader 配置修正、部分 Mixin DEBUG `.mixin.out` 清理提示。没有通过删除世界、补资源或隐藏日志消除这些信息。

最终独立审计结果：

- 12 轮所有游戏与配置 metrics 端口均实际 TCP 拒绝连接，共 24 个不同端口；受限轮仅证明清理后关闭，不追认为正常停机通过。
- 每轮 `processCleanup.completed=true`、`remainingOwnedProcesses=0`；成功轮 `forcedPids=[]`。`/proc` 未发现本组 scratch / target 工作目录或目标命令的残留进程，两项失败自有 PID 已清理。
- 10 个 smoke 排他 `lock` 均不存在；`lslocks --json` 未发现本组 scratch 下的活动内核锁。保留世界 `session.lock` 文件，不以文件存在误判活动锁，不删真实锁。
- [开始基线](../build/verification-2.5.0/neo-a-baseline.json) 对比最终审计：76 个原 tracked 文件内容均未变化；真实 `run/` 的 38 个普通文件全部哈希一致且无新增文件。真实 EULA 仅只读并由 harness 复制到隔离 scratch。
- 除本文外，新增日志、结果和审计数据仅在 ignored `build/` 下。这些证据不随 Git 自动提交，交付归档时应连同固定 runs 目录、build 日志与测试 XML 一起保留。没有 commit / push，没有清缓存或干预其他组进程。

**覆盖边界**：游戏协议只验证真实安装服的服务列表 Status/Ping 与分片握手，**未做真实认证 Login、玩家入服、客户端玩法或其它 mod 整合兼容性验证**。scratch 仅安装 exporter，online-mode 保持 true；使用回环地址、低视距与 `sync-chunk-writes=false`，因此不外推公网安全性、生产持久化、压力稳定性或真实世界同步停机耗时。默认回归按用户要求省略 CLI reuse flag，harness 写入 `reuseMinecraftPort=false`；不是额外测试删除配置键后的配置迁移行为。
