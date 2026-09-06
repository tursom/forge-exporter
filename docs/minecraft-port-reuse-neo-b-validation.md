# Minecraft 端口复用 2.5.0：Neo-B 最终验证

## 最终结论：共享生命周期修复后

**本节至“历史阶段”之前是当前有效的最终复验。** 2026-09-06 12:42 UTC 起，针对已修复共享生命周期的工作区重新执行 11 个目标的完整 `build` 与实际 `verifyArchive`，11 轮 reuse smoke 和额外 neoforge-1.21.11、neoforge-26.2 两轮 default 均通过，最后一轮于 **12:59:26.958 UTC** 正常结束。共 **11/11 build PASS、13/13 smoke verified、0 NPE、0 本模组异常**；没有失败重跑、源码修复或网络重试。production 稳定是父任务给定背景，本组没有重启、探测或修改真实 run/production。

旧阶段全部矩阵运行发生在共享生命周期两处修复之前，因此只能证明旧 SHA。下面最终表的 **11 个 JAR SHA 全部不同于旧阶段**，13 轮均重新读字节核实 `current = evidence = installed = result.jarSha256`，不能用相同的 `2.5.0` 版本号代替产物身份。HEAD 为 `a53686e7f97f93861cfb693522eef401379f02d4`，工作区有父任务既存未提交修改；本报告使用 JAR SHA，不将 HEAD 当作这些未提交实现的完整源码标识。

### 修复与父轮证据

本组开始时已确认 [MinecraftPortMetricsEndpoint.java](../transport-netty/src/main/java/live/noumifuurinn/exporter/MinecraftPortMetricsEndpoint.java) 的 child initializer `run.closed` 路径使用 `channel.eventLoop().execute(() -> channel.close())`，`Sniffer.handlerAdded` 中 `track` 失败路径使用 `ctx.executor().execute(() -> ctx.close())`。关闭排队到注册/`channelActive` 传播后执行，避免旧 MC 尚未设置 channel 字段就收到 `channelInactive`。本组未再修改这两处源码。

- 当前 endpoint 源文件 SHA-256：`5d927263b7b4d14427ac02c634323b3353e3f50211de64836b28aaa40d328b34`；本组开始至清理审计未变。
- 父轮 Embedded 红绿日志已按原字节另存：[red](../build/verification-2.5.0-final/neo-b-parent-lifecycle.red.log)、[green](../build/verification-2.5.0-final/neo-b-parent-lifecycle.green.log)。red 明确是 `acceptedButNotRegisteredChildIsClosedIfEndpointStopsBeforeInitialization` 断言失败；green 为修复后的 Netty test 成功。本组 11 次构建均再次执行包含 `active, inactive` 顺序断言的该测试，不为重现 red 而回退源码。
- 父轮 [Forge 1.16.5](../build/diagnostics/port-close/runs/2026-09-06T12-37-56.377Z-1.16.5-reuse-overlap-fixed/result.json) 与 [Forge 1.18](../build/diagnostics/port-close/runs/2026-09-06T12-37-56.397Z-1.18-reuse-overlap-fixed/result.json) 修复后实服交叠记录均为 10 批、每批 connected 1000，共各 **10000 连接、0 NPE、stop 0、未强杀**。本组读取 result 与完整 server.log 复核，没有重跑这两组压力测试；这些是 Forge 证据，不扩大为 Neo-B 11 目标的同等压力覆盖。
- 父轮原始路径、日志副本 SHA 与实服结果文件 SHA 见 [neo-b-parent-evidence.json](../build/verification-2.5.0-final/neo-b-parent-evidence.json)。

### 最终命令与环境

命令从 `/root/dev/mc` 执行，JDK 环境与旧阶段完全一致。每次 build 明确传入 `-PcoreTestJavaVersion=<matrixjava>`、`--max-workers=2`；外层工具 timeout **650 秒**，smoke 内层 **600 秒**，本组只通过 `multi_tool_use.parallel` 最多并发两个任务、最多两个游戏 JVM，不占用父任务另两组的目标。本轮为完整 `build` 任务图，正常复用既有 Gradle/NeoForm 缓存，不声称清缓存或 `--rerun-tasks`。

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs -Ptarget=<target> \
  -PcoreTestJavaVersion=<matrixjava> build --max-workers=2 \
  > forge-exporter/build/verification-2.5.0-final/<target>.build.log 2>&1

env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs --target <target> \
  --reuse-minecraft-port --skip-install --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 \
  > forge-exporter/build/verification-2.5.0-final/<target>.reuse.log 2>&1
```

两轮 default 使用同一环境与参数，仅省略 `--reuse-minecraft-port`，输出为 `<target>.default.log`。harness 显式写入 `reuseMinecraftPort=false`，不是配置文件完全缺省该键的测试。全部 stdout/stderr 保留在新目录 [verification-2.5.0-final](../build/verification-2.5.0-final/)，未覆盖旧目录日志或旧 runs 证据。

actualJDK 已逐轮核对 `java.log`、`result.java`、`result.launch[0]`：**J21** 为 `/usr/lib/jvm/java-21-openjdk/bin/java`、OpenJDK `21.0.12.1+1`；**J25** 为 `/tmp/forge-exporter-jdks/jdk-25/bin/java`、Temurin `25.0.4.1+1-LTS`。Gradle 8.13 入口仍用 J21，26.x 游戏和 core tests 用 J25。1.21.5/.6/.7 的 `--universe .../server/.` 由既有 harness 自动保留，本组未改 path harness；26.2 的有界初始 Status 就绪等待也未改动。

### 最终构建矩阵

所有行 build、实际 `verifyArchive`、reuse 均 PASS。每目标 XML 汇总 **75 项测试，失败/错误/跳过均 0**：core 27、JDK transport 2、Jetty 14、Netty 32（Endpoint 25 + Loopback 7）。Netty test 和 `verifyArchive` 均实际执行，不是旧测试输出代替本次任务。完整 XML 路径、时间、文件 SHA 与 build 日志 SHA 见 [neo-b-audit.json](../build/verification-2.5.0-final/neo-b-audit.json)。

| 目标 | loader pin / 渠道 | matrixjava / actualJDK | 安装库 Netty | build 日志 / 耗时 |
| --- | --- | --- | --- | --- |
| neoforge-1.21.5 | 21.5.98 / stable | 21 / J21 | 4.1.118.Final | [PASS / 1m14s](../build/verification-2.5.0-final/neoforge-1.21.5.build.log) |
| neoforge-1.21.6 | 21.6.20-beta / beta | 21 / J21 | 4.1.118.Final | [PASS / 1m15s](../build/verification-2.5.0-final/neoforge-1.21.6.build.log) |
| neoforge-1.21.7 | 21.7.25-beta / beta | 21 / J21 | 4.1.118.Final | [PASS / 42s](../build/verification-2.5.0-final/neoforge-1.21.7.build.log) |
| neoforge-1.21.8 | 21.8.54 / stable | 21 / J21 | 4.1.118.Final | [PASS / 43s](../build/verification-2.5.0-final/neoforge-1.21.8.build.log) |
| neoforge-1.21.9 | 21.9.16-beta / beta | 21 / J21 | 4.1.118.Final | [PASS / 51s](../build/verification-2.5.0-final/neoforge-1.21.9.build.log) |
| neoforge-1.21.10 | 21.10.64 / stable | 21 / J21 | 4.1.118.Final | [PASS / 52s](../build/verification-2.5.0-final/neoforge-1.21.10.build.log) |
| neoforge-1.21.11 | 21.11.45 / stable | 21 / J21 | 4.2.7.Final | [PASS / 41s](../build/verification-2.5.0-final/neoforge-1.21.11.build.log) |
| neoforge-26.1 | 26.1.0.19-beta / beta | 25 / J25 | 4.2.7.Final | [PASS / 44s](../build/verification-2.5.0-final/neoforge-26.1.build.log) |
| neoforge-26.1.1 | 26.1.1.15-beta / beta | 25 / J25 | 4.2.7.Final | [PASS / 37s](../build/verification-2.5.0-final/neoforge-26.1.1.build.log) |
| neoforge-26.1.2 | 26.1.2.103 / stable | 25 / J25 | 4.2.7.Final | [PASS / 34s](../build/verification-2.5.0-final/neoforge-26.1.2.build.log) |
| neoforge-26.2 | 26.2.0.76 / stable | 25 / J25 | 4.2.15.Final | [PASS / 49s](../build/verification-2.5.0-final/neoforge-26.2.build.log) |

13 份 evidence JAR 均独立解包确认 `META-INF/accesstransformer.cfg` 与 `adapters/access/neoforge.cfg` 字节一致，开放 `ServerConnectionListener channels`。每份均有 **258 个**私有 HTTP codec 类，含 `live/noumifuurinn/lib/io/netty/handler/codec/http/HttpServerCodec.class`，无私有 Netty 核心、RTSP/SPDY，也无原始 `io/netty/**/*.class`（包括多版本路径）。私有 HTTP codec 为 `4.1.25.Final`，不与上表游戏 Netty 版本混淆。

### 最终运行路径

链接固定到每轮 `result.json`，其父目录保留 evidence JAR、server/debug/java/archive/metadata 日志、GC 命令和各阶段 `.prom`；不以 latest 代替固定路径。所有行 `verified`、exit 0 / signal null、`forcedPids=[]`、`remainingOwnedProcesses=0`、`portsClosed=true`，无 timeout/interruption。G/空关闭耗时取整为 ms；reuse 实际 metrics 端口等于 game，default 实际 metrics 等于配置端口。

| 目标 / 模式 | 最终证据 UTC | GC 前→后 | G / 空关闭 ms | 游戏 / 配置指标端口 |
| --- | --- | --- | --- | --- |
| neoforge-1.21.5 reuse | [2026-09-06T12-44-31.899Z](../build/smoke/neoforge-1.21.5/runs/2026-09-06T12-44-31.899Z/result.json) | 1→2 | 5005 / 5001 | 34279 / 38347 |
| neoforge-1.21.6 reuse | [2026-09-06T12-44-31.901Z](../build/smoke/neoforge-1.21.6/runs/2026-09-06T12-44-31.901Z/result.json) | 0→1 | 5001 / 5001 | 33843 / 39277 |
| neoforge-1.21.7 reuse | [2026-09-06T12-47-09.788Z](../build/smoke/neoforge-1.21.7/runs/2026-09-06T12-47-09.788Z/result.json) | 0→1 | 5004 / 5006 | 40691 / 44731 |
| neoforge-1.21.8 reuse | [2026-09-06T12-47-09.790Z](../build/smoke/neoforge-1.21.8/runs/2026-09-06T12-47-09.790Z/result.json) | 1→2 | 5004 / 5004 | 33143 / 46409 |
| neoforge-1.21.9 reuse | [2026-09-06T12-49-48.440Z](../build/smoke/neoforge-1.21.9/runs/2026-09-06T12-49-48.440Z/result.json) | 1→2 | 5002 / 5001 | 35907 / 42291 |
| neoforge-1.21.10 reuse | [2026-09-06T12-49-48.468Z](../build/smoke/neoforge-1.21.10/runs/2026-09-06T12-49-48.468Z/result.json) | 0→1 | 5012 / 5001 | 42399 / 40659 |
| neoforge-1.21.11 reuse | [2026-09-06T12-52-39.076Z](../build/smoke/neoforge-1.21.11/runs/2026-09-06T12-52-39.076Z/result.json) | 0→1 | 5003 / 5006 | 45689 / 39455 |
| neoforge-26.1 reuse | [2026-09-06T12-52-39.082Z](../build/smoke/neoforge-26.1/runs/2026-09-06T12-52-39.082Z/result.json) | 0→1 | 5006 / 5009 | 37475 / 40361 |
| neoforge-26.1.1 reuse | [2026-09-06T12-55-20.138Z](../build/smoke/neoforge-26.1.1/runs/2026-09-06T12-55-20.138Z/result.json) | 0→1 | 5006 / 5001 | 42839 / 35471 |
| neoforge-26.1.2 reuse | [2026-09-06T12-55-20.147Z](../build/smoke/neoforge-26.1.2/runs/2026-09-06T12-55-20.147Z/result.json) | 0→1 | 5002 / 5001 | 40029 / 35365 |
| neoforge-26.2 reuse | [2026-09-06T12-57-55.818Z](../build/smoke/neoforge-26.2/runs/2026-09-06T12-57-55.818Z/result.json) | 0→1 | 5004 / 5007 | 41557 / 39687 |
| neoforge-1.21.11 default | [2026-09-06T12-56-30.752Z](../build/smoke/neoforge-1.21.11/runs/2026-09-06T12-56-30.752Z/result.json) | 1→2 | 不适用 | 44415 / 45275 |
| neoforge-26.2 default | [2026-09-06T12-59-08.662Z](../build/smoke/neoforge-26.2/runs/2026-09-06T12-59-08.662Z/result.json) | 0→1 | 不适用 | 44803 / 37417 |

每轮 reuse 全部 checks 逐字段通过：安装 URL/SHA 标记匹配、Done、8 项游戏指标、JVM memory/threads、公共标签、有限且前进的 tick、强制 GC 计数增加、entities reloadOff/reloadOn、复用→独立→复用、Prometheus disable→restore、正常 stop 0。9 个 Status/Pong 阶段为 beforeScrape、fragmentedHandshake、afterTransportChecks、reloadOff、reloadOn、dedicatedMode、sharedModeRestored、prometheusDisabled、prometheusRestored，全部 `pongVerified=true`；其中 7 个对应阶段配置独立端口关闭。HTTP `GET ` 四次分片发送返回 200/完整指标，游戏握手分片通过，未知 GET 404、POST 405。仅 G 和空连接均 `closedByServer=true`，实测约 5 秒、严格小于各自 `deadlineMs=8000`，没有客户端超时销毁冒充成功。

两轮 default 通过独立模式自己的全部 checks：指标/标签/tick/GC、entities 两向重载、beforeScrape/reloadOff/reloadOn 三个 Status/Pong、stop 0 和两端口关闭。default 不重做复用专属分片、首包期限或模式切换，这些已由同一 SHA 的各自 reuse 轮覆盖。

### 最终 SHA-256

下表是 **JAR SHA-256**，不是 result JSON 文件哈希。四方路径为：current `build/<target>/libs/forgeexporter-2.5.0-<target>.jar`，installed `build/smoke/<target>/server/mods/` 下同名 JAR，evidence 为上表每轮目录下同名 JAR，result 为该轮 `result.json.jarSha256`。两个 default 目标均逐轮核对 reuse/default 独立证据副本。

| 目标 | 最终 current = installed = evidence = result.jarSha256 |
| --- | --- |
| neoforge-1.21.5 | `83203dabe6f21eae34f2fabf3ef195fc1c198e544f7f0ca786dced640be69e80` |
| neoforge-1.21.6 | `070f740dc22de58058adb25cde193b034e8193ff22d8a124f1a18d026eca46cd` |
| neoforge-1.21.7 | `a7c3d7f36413f4c031025b7f921169dee1f398e49c10515c04f0892e743287c5` |
| neoforge-1.21.8 | `06928ef84b82ba58447c8582287968d7517342c8caed56dca5afecf173ddb418` |
| neoforge-1.21.9 | `1a4aae38de71d09f3e35b742121f24b68f0b5cc4c4b750485410f691fa5dad20` |
| neoforge-1.21.10 | `21ab822c757818f24b22031f9d30eb6d94ca7309e262226a250a15b0ee1f2633` |
| neoforge-1.21.11（两轮） | `4a4e5ae50c8969a38728d63e1184f2b2264428922b8e45e4aa72b0d6842e0d37` |
| neoforge-26.1 | `aa8016a7beda3a43048c44c11c1a27d7aa11bcd674f8eea726898e39e8ffe502` |
| neoforge-26.1.1 | `cf64230f5135fa3dc103104fc0e1807c30656a49278d7ac4c3c00dfc520f61a5` |
| neoforge-26.1.2 | `828da7fb3528bb79be227be60175c688834948b7f2314bd682522d7e4fc39df2` |
| neoforge-26.2（两轮） | `a321d07487bc66d12cdecef7cdf2ce8cfc5817f442c15b3a5f835bf156389ce9` |

[最终审计 JSON](../build/verification-2.5.0-final/neo-b-audit.json) 记录四方实体路径与哈希、旧 SHA、result JSON 自身哈希、全部 evidence 文件哈希、完整 checks、actualJDK 和逐文件异常/网络证据。13 份命令输出 JSON 与对应 result 深比较一致，原始 result 没有改写。

### 最终异常与覆盖边界

完整 13 组 server/debug 日志补充扫描 `NullPointerException`、`ClassNotFoundException`、`NoClassDefFoundError`、`NoSuchMethodError/Exception`、`IllegalAccessError`、`LinkageError`、`AbstractMethodError`，同时枚举所有 Exception/Error/ERROR 行并检查 exporter 堆栈。**NPE 0、NoSuchMethod 0、本模组异常 0、未分类异常 0**。以下诊断原样保留，不声称“零告警”：

- 1.21.9 reuse：NeoForge `MLClassLoaderContextSelector` ClassNotFound，明确 `Falling back to default`，发生在 FML/Log4j 启动路径，无 exporter 栈。
- 1.21.11、全部 26.x reuse 及两轮 default：DebugFile appender 的 kqueue Native 初始化失败，根因为 `Only supported on OSX/BSD`。本机 Linux，各轮随后有 native epoll `.so` 成功加载；这是上游平台探测，不判为本模组异常。
- 全部 26.x reuse 和 26.2 default：Netty `CleanerJava9` 的 `UnsupportedOperationException: sun.misc.Unsafe unavailable` DEBUG 探测堆栈，日志明确 Java 25+ 默认不可用，调用链来自 NeoForge `GenericPacketSplitter`。另保留 JNA native-access 与 JOML Unsafe 弃用警告，没有为消除日志更改 JVM 参数。
- 全部 13 轮：SLF4J 无 provider/NOP logger；另有非交互终端、配置补全警告，1.21.5 至 1.21.8 有 union 资源 URL schema 警告。
- 1.21.11 default 的 [server.log](../build/smoke/neoforge-1.21.11/runs/2026-09-06T12-56-30.752Z/server.log) 另有 Minecraft `handleDisconnection() called twice` WARN，无异常栈或 NPE；原样保留，不把它改写成日志完全干净。

1.21.5 至 1.21.10 各轮同时记录 native epoll 库加载与 `Using epoll channel type`。其余 7 轮只直接证明 native epoll 库加载，未抓取活体 Channel/IoHandler 类型，不扩大为类型实测。全部 pin/channel 与矩阵一致，上游 beta 仍为 beta。

本轮只验证隔离安装服与服务列表 Status/Ping，不含玩家认证 Login、实际游玩、整合包、跨 OS、强制 NIO、长时负载、公网攻击验证或生产同步世界写入。Neo-B 没有执行父轮 Forge 的 10000 连接压力。本轮保持低视距与 `sync-chunk-writes=false`，不能据此证明真实世界持久化耗时。

### 最终清理与变更边界

[neo-b-cleanup.json](../build/verification-2.5.0-final/neo-b-cleanup.json) 于 **2026-09-06T13:04:42.062Z** 再次核对新旧共 26 条记录的全部游戏/配置指标端口，**51 个去重端口全部 ECONNREFUSED**。新 13 轮全部正常 stop，无强杀/timeout/interruption；11 个 harness lock 不存在，`lslocks` 无本组 scratch 活动锁，`/proc` 无本组服务器或 target 构建残留。世界 `session.lock` 文件不删除，文件存在不等于活动内核锁。仅剩的 Java PID 1132231、1134256 在开始前已存在，不属于本组，未停止它们；本组 single-use Gradle daemon 已退出。

[neo-b-baseline.json](../build/verification-2.5.0-final/neo-b-baseline.json) 保存起始 tracked 及既存未跟踪源码/文档哈希。本组仅编辑本文档，其余输出是 ignored 构建/日志/审计证据；未改生产源码、harness、其它 tracked 文件，未 commit/push。**不能声称整个共享工作区其它 tracked 字节都没变**：只读审计发现 `README.md` 于 12:48:15.959 UTC 被并发修改，起始 SHA `fbef8e1c6708dc3080f916bbb0f42d10582ed7f555d72dd96bb5a5760735ce32`，复核 SHA `ad50f6178a7ef08cfca0e721fc8c09c62632dba5ca640ca3dfcfd78035c0eef8`。本组没有写入或回滚 README；源码、测试、构建配置和 harness 基线一致，详情保留在 cleanup。

原始 `run/eula.txt` 前后 SHA 均为 `2b0dec5efaa72c8f567cc2ce23146dd9d83c01ce0fae7f5b3cab860195a8011b`。没有写入真实 run/world、配置、原始 EULA 或操纵 production 进程；harness 仅复制 EULA 到各目标隔离 server。

## 历史阶段：生命周期修复前，已被取代

**以下至文末全部为 2026-09-06 11:40 至 12:00 UTC 旧阶段记录。** 旧表与旧日志保留用于追溯，不能证明修复后源码或上方最终 JAR。以下“本轮”“本次”“current/installed 一致”“最终”等措辞均指旧阶段当时状态；当前 build/installed 已由上方新 SHA 取代，旧 evidence 和 result 保持原样。

### 历史结论与范围

2026-09-06 执行本轮验证：Neo-B 的 11 个目标全部完成 `build`、实际执行的 `verifyArchive` 和复用模式 smoke；额外 neoforge-1.21.11、neoforge-26.2 默认独立模式回归也通过，共 13 轮 `verified`。每目标构建一次、复用一次，额外目标独立模式各一次，无失败重跑、无网络重试、无源码修复、无缓存伪造。

本报告只证明下列精确 2.5.0 产物在隔离安装服上的行为，不引用 2.4 smoke 结果作为 2.5.0 运行证明。仅复用已有官方安装器完成的服务端库，安装标记 URL/SHA 与本次矩阵和 result 一致。全部原始证据保留，不以 `latest` 替代每轮记录。

本次唯一新增的非构建产物文件为本报告；其它 tracked 文件相对开始时字节未变。保留工作区原有修改，不 commit/push，不修改 `run/world`、原始 EULA 或其它真实服务器数据。harness 仅向 `build/smoke/<target>/server` 复制原始 EULA，使用该处已有隔离测试世界。

### 历史命令与环境

工作目录 `/root/dev/mc`。每个目标先完成以下 build 并确认 `Verified installable archive:`，然后执行 smoke。最多两个任务通过 `multi_tool_use.parallel` 并行，每次外层工具 timeout 650 秒，smoke 总预算 600 秒，Gradle `--max-workers=2`。构建使用 single-use daemon，结束自动退出。

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs -Ptarget=<target> \
  -PcoreTestJavaVersion=<matrixjava> build --max-workers=2

env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs --target <target> \
  --reuse-minecraft-port --skip-install --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600
```

默认独立模式的两轮使用同一环境与 smoke 命令，仅省略 `--reuse-minecraft-port`。这是 harness 默认选择独立模式的回归；harness 写入显式 `reuseMinecraftPort = false`，不是配置文件完全缺省该键的测试。

日志根目录为 [`build/verification-2.5.0`](../build/verification-2.5.0/)，每目标保留 `<target>.build.log`、`<target>.reuse.log`，额外两轮为 `<target>.default.log`。stdout/stderr 均完整重定向到对应文件。

actualJDK（不是仅根据矩阵推断）：

- **J21**：`/usr/lib/jvm/java-21-openjdk/bin/java`，OpenJDK `21.0.12.1+1`，版本日期 2026-08-18，64-Bit Server VM。所有 Gradle 入口均由此 JDK 启动；1.21.x 游戏进程也用此 JDK。
- **J25**：`/tmp/forge-exporter-jdks/jdk-25/bin/java`，Temurin `25.0.4.1+1-LTS`，版本日期 2026-08-18，64-Bit Server VM。26.x 游戏进程使用此 JDK，`coreTestJavaVersion=25`；Gradle 本身仍用 J21。
- 各轮 `java.log` 与 `result.json.java` 保存完整 `java -version`，`result.json.launch` 保存实际启动路径。未移除 1.21.5/.6/.7 的 `--universe .../server/.`，由现有 harness 自动处理。
- 26.2 使用现有 30 秒有界初始 Status/Pong 就绪等待，未改动 Done 判定或放宽帧/Pong 校验。结果未记录内部探测失败次数，不能声称该轮一定触发了就绪重试。

### 历史目标矩阵

所有行均为 build + verifyArchive + reuse **PASS**，Netty 测试均为 **32/32**，失败/错误/跳过均为 0。测试 XML 按目标隔离在 `build/<target>/shared/transport-netty/test-results/test/`，包含 25 个 Endpoint 测试和 7 个 Loopback 测试；结构化汇总见 [`neo-b-tests.json`](../build/verification-2.5.0/neo-b-tests.json)。

| 目标 | loader pin | 渠道 | matrixjava / actualJDK | 安装库 Netty | 网络证据 |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.21.5 | 21.5.98 | stable | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.6 | 21.6.20-beta | beta | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.7 | 21.7.25-beta | beta | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.8 | 21.8.54 | stable | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.9 | 21.9.16-beta | beta | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.10 | 21.10.64 | stable | 21 / J21 | 4.1.118.Final | E |
| neoforge-1.21.11 | 21.11.45 | stable | 21 / J21 | 4.2.7.Final | L |
| neoforge-26.1 | 26.1.0.19-beta | beta | 25 / J25 | 4.2.7.Final | L |
| neoforge-26.1.1 | 26.1.1.15-beta | beta | 25 / J25 | 4.2.7.Final | L |
| neoforge-26.1.2 | 26.1.2.103 | stable | 25 / J25 | 4.2.7.Final | L |
| neoforge-26.2 | 26.2.0.76 | stable | 25 / J25 | 4.2.15.Final | L |

**E**：每轮 `debug.log` 同时记录 native epoll `.so` 成功加载与 `Using epoll channel type`，确认游戏使用 native epoll。

**L**：每轮（包括两轮 default）`debug.log` 记录 `Successfully loaded the library /tmp/libnetty_transport_native_epoll_x86_64....so`，没有旧版 `Using epoll channel type` 行。确认 native epoll 库成功加载，但没有额外抓取活体 Channel/IoHandler 类型，不把库加载证据扩大为直接类型证明，也不因缺少旧日志而误判 NIO。没有强制 NIO 回归；Netty 4.2 的 kqueue 平台探测诊断另见下文。

Beta pin 保持原样；成功运行不将上游 beta 宣称为 stable。

### 历史每轮运行证据

下表时间戳均为 UTC。每行证据目录为 `build/smoke/<target>/runs/<时间戳>/`；链接直接指向该轮 `result.json`。同目录还包含固定的 2.5.0 JAR、`java.log`、`archive.log`、`metadata.log`、`server.log`、`debug.log`、GC 命令及各阶段 `.prom` 文件。所有行均 `verified`、exit code 0 / signal null，`forcedPids=[]`、`remainingOwnedProcesses=0`、`portsClosed=true`。

`全量` 表示下面定义的全部复用 checks 均已逐字段核对；`独立` 表示默认模式自己的全部 checks，通过不等于额外重跑复用专属 checks。G/空耗时单位 ms，保留到整数，原始浮点值在 result 中。

| 目标 / 模式 | 本轮证据时间戳 | GC 前→后 | checks | G / 空关闭 | 游戏端口 / 配置指标端口 |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.21.5 reuse | [2026-09-06T11-40-40.703Z](../build/smoke/neoforge-1.21.5/runs/2026-09-06T11-40-40.703Z/result.json) | 0→1 | 全量 | 5004 / 5002 | 36593 / 34795 |
| neoforge-1.21.6 reuse | [2026-09-06T11-40-40.678Z](../build/smoke/neoforge-1.21.6/runs/2026-09-06T11-40-40.678Z/result.json) | 1→2 | 全量 | 5002 / 5001 | 46771 / 44977 |
| neoforge-1.21.7 reuse | [2026-09-06T11-43-37.526Z](../build/smoke/neoforge-1.21.7/runs/2026-09-06T11-43-37.526Z/result.json) | 0→1 | 全量 | 5002 / 5045 | 44511 / 40659 |
| neoforge-1.21.8 reuse | [2026-09-06T11-43-37.529Z](../build/smoke/neoforge-1.21.8/runs/2026-09-06T11-43-37.529Z/result.json) | 0→1 | 全量 | 5004 / 5004 | 40415 / 43131 |
| neoforge-1.21.9 reuse | [2026-09-06T11-46-48.522Z](../build/smoke/neoforge-1.21.9/runs/2026-09-06T11-46-48.522Z/result.json) | 0→1 | 全量 | 5001 / 5001 | 45305 / 37233 |
| neoforge-1.21.10 reuse | [2026-09-06T11-46-48.529Z](../build/smoke/neoforge-1.21.10/runs/2026-09-06T11-46-48.529Z/result.json) | 0→1 | 全量 | 5001 / 5001 | 45291 / 36261 |
| neoforge-1.21.11 reuse | [2026-09-06T11-50-44.639Z](../build/smoke/neoforge-1.21.11/runs/2026-09-06T11-50-44.639Z/result.json) | 0→1 | 全量 | 5003 / 5005 | 34225 / 39421 |
| neoforge-26.1 reuse | [2026-09-06T11-50-44.648Z](../build/smoke/neoforge-26.1/runs/2026-09-06T11-50-44.648Z/result.json) | 0→1 | 全量 | 5002 / 5001 | 33365 / 37785 |
| neoforge-26.1.1 reuse | [2026-09-06T11-56-12.076Z](../build/smoke/neoforge-26.1.1/runs/2026-09-06T11-56-12.076Z/result.json) | 0→1 | 全量 | 5002 / 5002 | 37493 / 36499 |
| neoforge-26.1.2 reuse | [2026-09-06T11-56-12.083Z](../build/smoke/neoforge-26.1.2/runs/2026-09-06T11-56-12.083Z/result.json) | 0→1 | 全量 | 5001 / 5001 | 46405 / 40371 |
| neoforge-26.2 reuse | [2026-09-06T11-59-07.856Z](../build/smoke/neoforge-26.2/runs/2026-09-06T11-59-07.856Z/result.json) | 0→1 | 全量 | 5001 / 5001 | 42397 / 37181 |
| neoforge-1.21.11 default | [2026-09-06T12-00-13.514Z](../build/smoke/neoforge-1.21.11/runs/2026-09-06T12-00-13.514Z/result.json) | 0→1 | 独立 | 不适用 | 38605 / 44433 |
| neoforge-26.2 default | [2026-09-06T12-00-13.524Z](../build/smoke/neoforge-26.2/runs/2026-09-06T12-00-13.524Z/result.json) | 1→2 | 独立 | 不适用 | 40091 / 43343 |

全量复用 checks 的实际通过内容：

1. 安装标记、Done、8 项游戏指标、JVM memory/threads、公共 server 标签、有限且实际前进的 tick 指标。
2. **9 个 Status/Pong 阶段**：`beforeScrape`、`fragmentedHandshake`、`afterTransportChecks`、`reloadOff`、`reloadOn`、`dedicatedMode`、`sharedModeRestored`、`prometheusDisabled`、`prometheusRestored`；每项 `pongVerified=true`，分片游戏握手 `fragmented=true`。
3. **7 个配置独立端口关闭阶段**：上述阶段除 `fragmentedHandshake` 与 `dedicatedMode` 外均检查 TCP 拒绝连接。切独立模式时该端口应实际开放，所以不把这一阶段计为关闭。
4. HTTP `GET ` 前缀逐字节分四次延迟发送，响应 200、完整指标及标签通过；未知路径 GET 为 404，POST `/metrics` 为 405。
5. 仅 `G` 与空连接分别由服务端主动关闭，均约 5 秒，小于客户端 8 秒兜底期限；不是本地强制销毁冒充成功。
6. `jcmd GC.run` 成功，GC pause count 相比命令前增加；entities 热重载关闭/恢复均通过。
7. 复用→独立→复用、Prometheus disable→restore 全部通过，切换期间逐阶段重新校验游戏 Status/Ping。复用时实际 metrics 端口等于 game，不把未监听的配置端口当成可用端点。
8. 正常 `stop`、exit 0、游戏与配置指标端口关闭、无 exporter 类加载错误、清理完成、无 timeout/interruption。

默认独立模式两轮：`reuseMinecraftPort=false`，实际 metrics 端口等于配置端口且不等于 game；指标、标签、tick、GC、entities reloadOff/reloadOn、三个 Status/Pong 阶段（beforeScrape/reloadOff/reloadOn）、正常停服与端口关闭均通过。复用专属分片、404/405、首包超时和模式切换已经由各自前一轮覆盖，未声称 default 重做了这些检查。

### 历史产物哈希与归档

逐轮重新读取并计算以下三份实体文件 SHA-256，与第四方 `result.json.jarSha256` 比较，13/13 一致；stdout `.reuse.log` / `.default.log` 的 JSON 也与对应 `result.json` 深比较一致：

- current：`build/<target>/libs/forgeexporter-2.5.0-<target>.jar`
- installed：`build/smoke/<target>/server/mods/forgeexporter-2.5.0-<target>.jar`
- evidence：该轮 `runs/<时间戳>/forgeexporter-2.5.0-<target>.jar`
- result：该轮 `result.json.jarSha256`

1.21.11、26.2 的 reuse/default 使用相同当前 JAR，二者各自的独立证据副本均重新计算哈希，不用 default 的结果替代 reuse 的结果。

| 目标 | 历史执行时 current = installed = evidence = result.jarSha256 |
| --- | --- |
| neoforge-1.21.5 | `7658c422b10d7d0d46342aab0eba9658dd8ef80c5c08413df357ecdc7a6c5754` |
| neoforge-1.21.6 | `1b113fdb41ce54840f8a2fbb2475bacc1f3e8277e1fb3114beef1b8f7c8976ad` |
| neoforge-1.21.7 | `d8c9bc18d39a49797c29281512032093fe9088c0ec28a28badb2e3da358ac6e5` |
| neoforge-1.21.8 | `59a9022b880bcd3b1aac0aa49289bd510153e36e897e3dd3081a9c5365426d8a` |
| neoforge-1.21.9 | `5806b8a193ad65819da0626b22615a4ffde5e0fc43ec2c47c010452276986f67` |
| neoforge-1.21.10 | `03a20b32cdb500b3b35614f7645435224ac764d8ce064086ef35d17b5b6a502b` |
| neoforge-1.21.11（两轮） | `4a335dcf92071766395b0a6ed0f06b717b47ced0b492644b9530c4622eba1715` |
| neoforge-26.1 | `2c93d9b3c4776e2e528cbba4490a6a1aba7f7c19a46cdb9e1889818fad6e6b73` |
| neoforge-26.1.1 | `09f04171c155b4fcafea4b40a1596c5e9b3636b3fabf9a5d05c91371ad22c1b0` |
| neoforge-26.1.2 | `20b2510c1b6b3e77b518cecc13b11542186f3a1d82bf6eb054327c33d512bc7c` |
| neoforge-26.2（两轮） | `adc465ec80f20c3abdc075433d40819e395bc525d23a5ca9f1f0e33ac11d36c8` |

每轮 result JSON 文件自身的 SHA-256 与完整四方审计值保存在 [`neo-b-audit.json`](../build/verification-2.5.0/neo-b-audit.json)，它还保存各轮 actualJDK、启动参数、端口、GC、原始网络证据及异常行。这里的 `resultJarSha256` 是产物哈希，`resultJsonSha256` 是结果文件哈希，两者不混用。

11 个 `verifyArchive` 均实际执行，验证最终可安装 JAR 的入口、元数据、所需 shaded 运行库、字节码版本及禁止原始依赖/游戏/loader 类等条件。另逐轮独立解包复查：

- `META-INF/accesstransformer.cfg` 与 `adapters/access/neoforge.cfg` 字节一致，开放项为 `public net.minecraft.server.network.ServerConnectionListener channels`。
- `live/noumifuurinn/lib/io/netty/handler/codec/http/HttpServerCodec.class` 存在。仅内置并重定位 `netty-codec-http:4.1.25.Final`，不能将其与游戏安装库 Netty 4.1/4.2 版本混淆。
- 没有原始 `io/netty/**/*.class`，包括多版本目录下的同类泄漏检查。没有通过打包另一套 Channel/Buffer/EventLoop 替代游戏 Netty。

### 历史告警与残余边界

完整 server/debug 日志均保留，并对 `ClassNotFoundException`、`NoClassDefFoundError`、`NoSuchMethodError`、`IllegalAccessError`、`LinkageError`、`AbstractMethodError` 做补充扫描。没有发现 `live.noumifuurinn` exporter 类加载错误或其它未归类的上述异常行。存在以下明确保留项，不报告为“日志零告警”：

- **全部 13 轮**：SLF4J 未找到 provider，使用 NOP logger 的三行告警。
- **1.21.9 reuse**：`net.neoforged.fml.log.MLClassLoaderContextSelector` ClassNotFound，日志明确 `Falling back to default`；这是 NeoForge 日志 ContextSelector 类，不是 exporter 类，服务与全部 checks 继续通过。
- **1.21.11、所有 26.x 的 reuse，以及两轮 default**：DebugFile appender 报 `io.netty.channel.kqueue.Native` 初始化失败，因 `Only supported on OSX/BSD`。这是本 Linux 环境的 kqueue 平台探测路径；同轮有 native epoll 成功加载，随后全部 smoke checks 通过。保留 appender ERROR/NoClassDefFoundError 堆栈，不修饰为无异常，也不将其归为本 mod 的类加载错误。

本轮源码对应 HTTP-only quota：已识别 HTTP 上限 64，待分类连接不占 HTTP 名额；method token 上限 32 字节，首包分类期限 5 秒，start 安装使用同一有界预算。32 个 Netty 测试验证这些实现的相关行为；真实安装服 smoke 未做恶意连接洪泛、限额压力或阻塞 boss loop 注入，不把单元测试结论扩大为公网抗攻击验证。

其它边界：只验证服务列表 Status/Ping，**无真实玩家认证 Login、无实际游玩、无真实整合包**。没有跨 OS/native 后端全覆盖、强制 NIO、长时负载、TLS/H2/Upgrade/keep-alive、Unix socket 复用或互联网暴露安全验证。隔离服采用回环端口、低视距与 `sync-chunk-writes=false`，不证明生产世界持久化及完整同步停机耗时。待分类总连接数仍需外部访问控制；无法强制终止忽略中断的自定义采集回调。

### 历史清理与变更约束

13 轮均正常 stop、exit 0，无强杀、自有子进程残留、timeout 或 interruption。最终审计重新对各轮游戏/配置指标端口做 TCP 检查，全部拒绝连接；11 个目标的 harness `lock` 均不存在，`/proc` 未见工作目录位于本组隔离服务端的残留进程。构建使用的 single-use daemon 已退出；未停止机器上预先存在的其它 Gradle/服务进程。

[`neo-b-tracked-baseline.json`](../build/verification-2.5.0/neo-b-tracked-baseline.json) 保存执行开始时全部 tracked 文件的 SHA-256；末尾复核差异为空。原始 `run/eula.txt` 前后 SHA-256 均为 `2b0dec5efaa72c8f567cc2ce23146dd9d83c01ce0fae7f5b3cab860195a8011b`。仅新增本报告及 ignored 构建/验证证据，未改其它 tracked 文件、未 commit/push。
