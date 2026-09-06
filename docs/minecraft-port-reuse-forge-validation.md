# 2.5.0 Minecraft 端口复用：Forge 最终验证

> **最终结论以末尾“共享生命周期修复后最终复验”为准。** 下方旧轮表格、SHA、NPE 残留风险及并发 factory 源码未重建说明均为历史记录，已被修复后的完整 12 Forge build/reuse 与两个 default 新证据替代。旧 NPE 原始日志保留，不删除、不改写为从未发生。

## 结论与范围

2026-09-06 执行，工作目录 `/root/dev/mc`，仓库为 `/root/dev/mc/forge-exporter`。本次负责矩阵中全部 **12 个 Forge 目标**，均为 stable，**无 Beta Forge**；不包含 NeoForge 组。

- 12/12 次 `build` 成功，均实际执行 `:platform:verifyArchive` 并输出 `Verified installable archive`，不是仅检查文件存在或复用旧的 smoke 结论。
- 12/12 次 `--reuse-minecraft-port` 已安装服务端 smoke 为 `verified`。
- 随后额外执行的 Forge 1.16.5、1.20.1 默认独立端口 smoke 为 `verified`。
- 14 次运行均正常 `stop`，退出码 0，未超时、未中断，无强杀 PID、无自有子进程残留。最终 28 个不同的记录端口全部拒绝连接，12 个目标锁均不存在。
- 每行 2.5.0 current JAR、server/mods installed JAR、该次证据 JAR、`result.jarSha256` 四者一致。默认模式运行后重新检查 reuse 行，仍一致。
- **这是指定验收检查通过，不是零告警声明。** 1.16.5、1.18 的 reuse 服务端日志出现 Minecraft `channelInactive` 路径 NPE，详见“告警与边界”；未修改实现、删日志或将告警隐藏为无异常。

仅新增本报告作为仓库文档，其他新增运行日志和审计辅助文件均在 `build/` scratch 下。本组没有修改其他 tracked 文件、真实 `run` 服务器、提交或推送；未干预其他组。开始时工作区已有修改，不将这些既有修改归于本次工作。12:05:12Z 的逐文件 SHA-256 复查与开始时的 tracked 基线一致；随后最终复查发现两个 transport 源文件发生并发更新，详见末节。本报告绑定表内已经验证的 JAR 字节，**不代表并发更新后源码重新构建的产物已经通过验证**。

## 执行方法

每个目标先构建再 smoke，最多两个目标通过 `multi_tool_use.parallel` 并发。每个外层构建或 smoke 工具调用 timeout 为 650 秒，smoke 内层总预算为 600 秒。`mkdir -p /root/dev/mc/forge-exporter/build/verification-2.5.0` 单独调用。构建与运行均未进行失败重试，也没有需要重试的网络失败。

每次命令均使用以下完整环境；`<target>` 和 `<java>` 按下一节逐行代入：

```bash
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs \
  -Ptarget=<target> -PcoreTestJavaVersion=<java> build --max-workers=2 \
  > forge-exporter/build/verification-2.5.0/<target>.build.log 2>&1

env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs \
  --target <target> --reuse-minecraft-port --skip-install --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 \
  > forge-exporter/build/verification-2.5.0/<target>.reuse.log 2>&1
```

额外两个默认模式命令使用完全相同的环境和 smoke 参数，仅省略 `--reuse-minecraft-port`，输出改为 `<target>.default.log`。没有覆盖 `.reuse.log` 或 reuse 的独立 `runs` 目录。

所有目标已有匹配官方安装器 URL 的完成标记，因此 `--skip-install` 成功。实际装入的是本次 2.5.0 构建，不是保留的 2.4.0 mod。服务器只在 `build/smoke/<target>/server` 启动，监听回环地址；只读取并复制用户既有、明确接受的 `run/eula.txt`，没有生成接受声明或改动该源文件。

统一入口实际使用 `/usr/lib/jvm/java-21-openjdk/bin/java` 运行 Gradle 8.13；JDK 为 OpenJDK `21.0.12.1+1`。游戏 JDK 与 Gradle JDK 分离，以下版本来自每次证据目录 `java.log` 和 `result.java`：

- J8：`/usr/lib/jvm/java-8-openjdk/bin/java`，OpenJDK `1.8.0_504-b01`，VM `25.504-b01`。
- J16：`/tmp/forge-exporter-jdks/jdk-16/bin/java`，Temurin `16.0.2+7`。
- J17：`/usr/lib/jvm/java-17-openjdk/bin/java`，OpenJDK `17.0.20.1+1`。
- JDK 25 环境按要求传入，但 Forge 组没有 Java 25 目标。

## 逐目标构建与归档

表中测试数为 XML 报告实际汇总，顺序为 core / transport-netty / transport-jetty；所有报告 failures、errors、skipped 均为 0。`-` 表示该目标不打包或构建 Jetty。测试证据位于 `build/<target>/shared/<module>/test-results/test/TEST-*.xml`。32 项 Netty 测试在每个 Forge 目标下均有对应报告，不借用其他组结果。

| 目标 | Forge 版本 | coreTestJavaVersion / 实际游戏 JDK | 测试数 | verifyArchive | AT | 原始 Netty 类 / 私有 codec | reuse |
| --- | --- | --- | --- | --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 / J8 | 29 / 32 / - | 通过 | legacy 一致 | 0 / 存在 | verified |
| forge-1.17.1 | 37.1.1 | 16 / J16 | 29 / 32 / - | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.18 | 38.0.17 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.18.1 | 39.1.2 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.18.2 | 40.3.12 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.19 | 41.1.0 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.19.1 | 42.0.9 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.19.2 | 43.5.2 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.19.3 | 44.1.23 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.19.4 | 45.4.5 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.20 | 46.0.14 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |
| forge-1.20.1 | 47.4.23 | 17 / J17 | 29 / 32 / 14 | 通过 | SRG 一致 | 0 / 存在 | verified |

逐 JAR 检查 `META-INF/accesstransformer.cfg` 与编译源文件逐字节相同，包括注释。实际开放字段为：

```text
# forge-1.16.5: adapters/access/forge-legacy.cfg
public net.minecraft.network.NetworkSystem field_151274_e # channels

# forge-1.17.1 至 forge-1.20.1: adapters/access/forge.cfg
public net.minecraft.server.network.ServerConnectionListener f_9703_ # channels
```

每行均无 `io/netty/**/*.class` 原始类，且有 `live/noumifuurinn/lib/io/netty/handler/codec/http/HttpServerCodec.class`。`verifyArchive` 还检查最终 reobf 归档的目标元数据、Forge pack 格式、基础类字节码上限、必需依赖以及禁止打入的游戏/加载器类。J8/J16 使用 JDK HTTP 而不带 Jetty，J17 包含 Jetty。

## 精确 SHA-256

每行以下四个值完全相同，表内写完整共同值，不能用相同版本号代替相同字节：

1. current：`build/<target>/libs/forgeexporter-2.5.0-<target>.jar`。
2. installed：`build/smoke/<target>/server/mods/forgeexporter-2.5.0-<target>.jar`。
3. evidence：下一节指定 reuse 目录内的同名 JAR。
4. result：同目录 `result.json` 的 `jarSha256`，同时与 `.reuse.log` 中 JSON 逐项一致。

| 目标 | current = installed = evidence = result.jarSha256 |
| --- | --- |
| forge-1.16.5 | `04617e7ef140ce90a0c1d78306660f64bccd4878b01e5ebc151f906752605742` |
| forge-1.17.1 | `f01585342f3fdd20bf223d7fe381c04e752fc9220d84711e0328112c20007a76` |
| forge-1.18 | `02539c2885ef51ee34a81e749b66a24155521dc0d4ecf094e32f8662f48ae768` |
| forge-1.18.1 | `7ee701062a6bd89290d444c353f8ad0c17caa680dc0134b4b97e12e5f1061093` |
| forge-1.18.2 | `540e2837bd26c99e4fa2cd34d715fe8a8ba6b449239ee520acb3479dbf1ee68a` |
| forge-1.19 | `78f58c0af0258f1184c5e23f0100dde17e29d954b80a3ec87a5e761aa803ca7a` |
| forge-1.19.1 | `06f7b8649a35e859f52906d821c340d1faada8fac3bcc11b1bbe220f144a4959` |
| forge-1.19.2 | `7e7cd9e76e7c1b0561b71e727b54bceacd5c7bf8cc8795161a4a32faacc270fa` |
| forge-1.19.3 | `7c0d2ca996029977a534b0d8bf616a520a7098eaceb608881b403ca9bef9efae` |
| forge-1.19.4 | `5f57f7b9a05a192a56b36df3203f5dc6ea3f8d479ff09af5c6d2cec87f3f297a` |
| forge-1.20 | `487da543bf163c28c68582959fe2343a092aa34cf2a661f29acb17eb7a4f1332` |
| forge-1.20.1 | `a382b5cdefbd42d2f4ea7508556ff3607c0a9bbfa4fdbb1d6b75911b7a4be821` |

## 固定 Reuse 证据

以下链接均指向本次明确的 `runs/<timestamp>/result.json`，**不使用 latest 选择规则**。该目录另有 `server.log`、`debug.log`、`java.log`、`archive.log`、`metadata.log`、`gc-command.log`、各阶段 `.prom` 与固定 JAR 副本。根路径均相对仓库。

每行命令日志为 `build/verification-2.5.0/<target>.build.log` 和 `<target>.reuse.log`；扩展审计结果为 `<target>.reuse.audit.json`。

| 目标 | 固定 result.json | 游戏端口 = metricsPort | configuredMetricsPort | 日志记录的网络实现 |
| --- | --- | --- | --- | --- |
| forge-1.16.5 | [11-40-01.227Z](../build/smoke/forge-1.16.5/runs/2026-09-06T11-40-01.227Z/result.json) | 42117 | 39981 | epoll/native |
| forge-1.17.1 | [11-40-01.228Z](../build/smoke/forge-1.17.1/runs/2026-09-06T11-40-01.228Z/result.json) | 41523 | 44993 | epoll/native |
| forge-1.18 | [11-43-53.569Z](../build/smoke/forge-1.18/runs/2026-09-06T11-43-53.569Z/result.json) | 44535 | 39275 | epoll/native |
| forge-1.18.1 | [11-45-54.998Z](../build/smoke/forge-1.18.1/runs/2026-09-06T11-45-54.998Z/result.json) | 42615 | 36731 | epoll/native |
| forge-1.18.2 | [11-48-13.582Z](../build/smoke/forge-1.18.2/runs/2026-09-06T11-48-13.582Z/result.json) | 40153 | 39189 | epoll/native |
| forge-1.19 | [11-50-26.578Z](../build/smoke/forge-1.19/runs/2026-09-06T11-50-26.578Z/result.json) | 33735 | 39013 | epoll/native |
| forge-1.19.1 | [11-52-35.109Z](../build/smoke/forge-1.19.1/runs/2026-09-06T11-52-35.109Z/result.json) | 45697 | 37651 | epoll/native |
| forge-1.19.2 | [11-54-16.360Z](../build/smoke/forge-1.19.2/runs/2026-09-06T11-54-16.360Z/result.json) | 37753 | 43629 | epoll/native |
| forge-1.19.3 | [11-56-00.293Z](../build/smoke/forge-1.19.3/runs/2026-09-06T11-56-00.293Z/result.json) | 39233 | 45341 | epoll/native |
| forge-1.19.4 | [11-58-05.361Z](../build/smoke/forge-1.19.4/runs/2026-09-06T11-58-05.361Z/result.json) | 39979 | 45727 | epoll/native |
| forge-1.20 | [12-00-13.452Z](../build/smoke/forge-1.20/runs/2026-09-06T12-00-13.452Z/result.json) | 45983 | 32795 | epoll/native |
| forge-1.20.1 | [12-01-58.998Z](../build/smoke/forge-1.20.1/runs/2026-09-06T12-01-58.998Z/result.json) | 37059 | 34919 | epoll/native |

所有 `server.log` 均明确出现 `Using epoll channel type`，不是根据 Linux 系统或 JDK 版本推测。没有以这些记录声称 NIO 实服覆盖。

## 逐行行为检查

每行均实际核对如下字段，表中“全通过”包含这些全部检查，不只是 `Done` 或 HTTP 200：

- `installed`、`done`、八种 Minecraft 指标、JVM memory/threads 指标、全体初始指标公共标签 `server="smoke-<target>"`、有限且实际前进的 tick 指标。
- 分片 Minecraft 握手、GET 前四字节分四次发送且得到 200/指标/标签、未知路径 404、POST `/metrics` 405。
- 不完整首包 `G` 与空 TCP 连接均由服务端主动关闭，客户端期限 8000 ms，非本地销毁冒充通过。
- `jcmd GC.run` 后 `gcPauseCounts.after > before`；entities 配置 `reloadOff` 和 `reloadOn`。
- `switchToDedicated`、`switchToShared`、`prometheusDisabled`、`prometheusRestored` 均为 true。
- 九阶段 Minecraft Status/Pong 均验证：`beforeScrape`、`fragmentedHandshake`、`afterTransportChecks`、`reloadOff`、`reloadOn`、`dedicatedMode`、`sharedModeRestored`、`prometheusDisabled`、`prometheusRestored`。每项 `pongVerified=true`。
- 七个共享或禁用阶段 `configuredMetricsPortClosed=true`；独立阶段实际在该配置端口 scrape，游戏端口仍通过 Status/Ping。
- `gracefulStop`、`portsClosed`、`noExporterClassloaderErrors` 为 true，exit.code=0；`forcedPids=[]`、`remainingOwnedProcesses=0`、`completed=true`。

| 目标 | 上述检查 | Status/Pong | GC 前 → 后 | G 首包关闭 ms | 空连接关闭 ms | stop / 最终两端口 |
| --- | --- | --- | --- | --- | --- | --- |
| forge-1.16.5 | 全通过 | 9/9 | 0 → 2 | 5001.18 | 5001.10 | 0 / 关闭 |
| forge-1.17.1 | 全通过 | 9/9 | 0 → 1 | 5003.03 | 5001.20 | 0 / 关闭 |
| forge-1.18 | 全通过 | 9/9 | 3 → 4 | 5003.34 | 5001.03 | 0 / 关闭 |
| forge-1.18.1 | 全通过 | 9/9 | 1 → 2 | 5002.18 | 5002.02 | 0 / 关闭 |
| forge-1.18.2 | 全通过 | 9/9 | 1 → 2 | 5003.58 | 5007.20 | 0 / 关闭 |
| forge-1.19 | 全通过 | 9/9 | 2 → 4 | 5006.83 | 5001.25 | 0 / 关闭 |
| forge-1.19.1 | 全通过 | 9/9 | 2 → 3 | 5002.92 | 5001.45 | 0 / 关闭 |
| forge-1.19.2 | 全通过 | 9/9 | 4 → 5 | 5001.60 | 5003.81 | 0 / 关闭 |
| forge-1.19.3 | 全通过 | 9/9 | 4 → 5 | 5001.79 | 5001.37 | 0 / 关闭 |
| forge-1.19.4 | 全通过 | 9/9 | 4 → 5 | 5001.76 | 5001.14 | 0 / 关闭 |
| forge-1.20 | 全通过 | 9/9 | 4 → 5 | 5001.40 | 5001.19 | 0 / 关闭 |
| forge-1.20.1 | 全通过 | 9/9 | 1 → 2 | 5001.42 | 5001.51 | 0 / 关闭 |

## 默认独立模式回归

在全部 12 个 reuse 目标成功之后执行。两个结果均 `reuseMinecraftPort=false`，游戏与 HTTP 使用不同端口；检查指标、公共标签、tick、强制 GC、entities 关闭/恢复、三个阶段 Status/Pong、正常停机、端口关闭和清理。默认模式不重复执行仅属于 reuse 的分片 HTTP、空连接及模式切换检查。

| 目标 | 实际 JDK / HTTP 实现 | 固定 result.json | 游戏 / metrics = configured | GC | Status/Pong | 结果 |
| --- | --- | --- | --- | --- | --- | --- |
| forge-1.16.5 | J8 / JDK HTTP | [12-03-15.752Z](../build/smoke/forge-1.16.5/runs/2026-09-06T12-03-15.752Z/result.json) | 44503 / 43271 | 0 → 2 | 3/3 | verified，stop 0 |
| forge-1.20.1 | J17 / Jetty | [12-03-15.838Z](../build/smoke/forge-1.20.1/runs/2026-09-06T12-03-15.838Z/result.json) | 36683 / 44609 | 0 → 2 | 3/3 | verified，stop 0 |

日志分别为 [forge-1.16.5.default.log](../build/verification-2.5.0/forge-1.16.5.default.log) 与 [forge-1.20.1.default.log](../build/verification-2.5.0/forge-1.20.1.default.log)。两个默认运行的四份 SHA-256 分别等于上述相应 reuse 行的完整哈希，游戏网络日志也均为 epoll。默认运行只替换 scratch `server/mods` 中相同字节的 JAR，没有覆盖已固定的 reuse 证据。

## 告警与边界

### 需要保留的异常告警

- Forge 1.16.5 reuse：`server.log` 第 51 行起出现 `exceptionCaught()` 内 NPE，堆栈从 `net.minecraft.network.NetworkManager.func_150718_a`、`NetworkManager.channelInactive` 开始。对应 [完整日志](../build/smoke/forge-1.16.5/runs/2026-09-06T11-40-01.227Z/server.log)。同目标默认模式没有记录到该异常。
- Forge 1.18 reuse：`server.log` 第 76 行起出现 `Cannot invoke "io.netty.channel.Channel.isOpen()" because "this.f_129468_" is null`，堆栈从 `net.minecraft.network.Connection.m_129507_`、`Connection.channelInactive` 开始。对应 [完整日志](../build/smoke/forge-1.18/runs/2026-09-06T11-43-53.569Z/server.log)。

这两处均在运行期间留下真实日志，未导致本次已定义的后续 HTTP、Status/Ping、重载、模式切换或停机断言失败。仅凭本次日志不将其断言为无害，也不将其归因成已经确认的上游或 exporter 根因；本验证任务没有进行定向复现或修复。**因此验收结论限定为所列检查通过，连接关闭路径异常仍是残留风险。** `noExporterClassloaderErrors` 仅代表 harness 指定的 exporter 类加载错误检查，不代表全日志无异常。

另一个记录限制：harness 的 `runtimeWarnings` 只收集特定模式的前 40 条，不完整包含 WARN/NPE。因此本报告额外检查原始 `server.log`，不能只读 `result.runtimeWarnings` 作为“无异常”证明。

### 其他日志提示

现代 J17 目标均出现 SLF4J 无 provider / NOP logger 提示，1.20.1 默认模式也有。日志还保留 Forge 对精简 smoke 配置补默认值、部分旧目标 teleport 命令歧义、现代 `union:` assets URL schema、复用 2.4.0 测试世界时的版本差异、非交互终端功能不足等提示。构建日志存在 Gradle 弃用提示。本次没有删除这些信息或以其不存在作为成功条件。

### 未覆盖范围

- 未做真实玩家 Login、认证、登录后的移动/世界交互；游戏协议覆盖仅服务列表 Status/Ping，`online-mode=true` 不等于已经验证登录。
- 未验证真实整合包、第三方网络修改模组及跨模组兼容性。
- 未验证启动后由其他模组动态另建 Minecraft listener；已验证的是现有监听器上的共享/独立切换与 Prometheus 禁用/恢复。
- 未另跑强制 NIO、其他 OS/native transport、生产网络或压力测试；本次实服网络路径仅日志明确记录的 epoll。
- scratch 使用小视距、既有测试世界与关闭同步区块写入配置，不代表生产世界持久化或大型世界停机耗时覆盖。
- HTTP quota 仅计 HTTP、method token 上限 32、bounded start 属于提交给本次验证的既有实现边界；本次没有修改这些实现，也不把 smoke 扩大解释为完整抗滥用或负载证明。

## 最终清理与审计

所有端口核对均使用回环 TCP 连接，只有 `ECONNREFUSED` 才认为关闭，超时不算通过。reuse 的 `ports.game` 与 `ports.metrics` 相同，审计额外包含 `configuredMetricsPort`，避免漏检曾经切换到的独立 listener。12 次 reuse 共 24 个不同端口，加两次默认模式的 4 个端口，共 28 个，全部关闭。

每次结果保存 `processCleanup`；最终另检查 `/proc` 中 Forge scratch 服务器及对应 build/smoke 命令进程，未发现残留，也未执行面向其他组的进程终止或锁删除。12:05:12Z 的 tracked 基线核对无变化；之后的复查发现以下两个文件于 12:07:10.944Z 并发更新，本组没有编辑或回退它们：

- `adapters/transport/jdk/live/noumifuurinn/MetricsTransport.java`。
- `adapters/transport/jetty/live/noumifuurinn/MetricsTransport.java`。

此变化晚于本组全部 build/smoke；随后再次核对 14 条 current/installed/evidence/result 哈希仍一致，因此不撤销这些精确 JAR 的运行证据，但不能用它们证明最新源码。没有擅自重建、覆盖已验证 JAR 或将他组变更纳入本次验证结论。并发变化的文件基线/current SHA 与时间记录见 [forge-concurrent-changes.json](../build/verification-2.5.0/forge-concurrent-changes.json)。

本地辅助证据：

- [逐行最终审计输出](../build/verification-2.5.0/forge-final-audit.log)：14 行，包含固定 recordDir、实际 Java、完整哈希、网络日志及端口关闭结果。
- [进程、锁与 tracked 基线核对](../build/verification-2.5.0/forge-cleanup.json)：2026-09-06T12:05:12Z，14 records、28 uniquePorts，processes/locks/trackedChangedSinceBaseline 均为空。
- `build/verification-2.5.0/<target>.<reuse|default>.audit.json`：四份哈希、完整 AT、全部 checks、清理及端口复查详情。
- `build/verification-2.5.0/forge-audit.mjs`：只读取本次明确 `.reuse.log` / `.default.log` 进行独立断言的 scratch 辅助脚本，没有改动生产 harness。

这些 `build/` 文件为本机可复核证据，不承诺进入版本控制或长期保留；本报告固定记录了路径与 SHA-256，没有将旧 2.4.0 结果冒充本次 2.5.0 结果。

## 共享生命周期修复后最终复验

### 最终结论与修复前后

2026-09-06 12:41Z 开始，13:02Z 完成首轮统一清理复查。本节替代前述旧轮的验收结论、产物表和源码未重建警告；旧轮内容仅作为修复前证据。**12/12 Forge 完整 build、12/12 reuse、2/2 default 均成功；14 次全部 checks 通过、stop 0，本轮未发现本模组相关异常。** 没有失败的 build/smoke，也没有重试或额外诊断运行。

父任务在旧全矩阵之后修复了共享生命周期的两处关闭顺序：`ParentHandler` child initializer 的 `run.closed` 分支改为 `channel.eventLoop().execute(() -> channel.close())`；`Sniffer.handlerAdded` 的 track 失败分支改为 `ctx.executor().execute(() -> ctx.close())`。两者让关闭排在 child 注册及 `channelActive` 传播后，避免旧 MC 尚未设置连接字段就收到 `channelInactive`。实现边界另见 [端口复用说明](minecraft-port-reuse.md)。

父任务交接提供的修复证据为 Embedded 生命周期测试先红后绿，以及与旧诊断相同 overlap 在 Forge 1.16.5、1.18 各 10000 次，新 JAR 的 NPE 均为 0、stop 0；本组不冒充执行了这些诊断。本组只重新执行完整 build/smoke，并独立核对新日志：旧轮两个原始 NPE 链接继续保留，本轮对应目标及其余 Forge 均未出现 NPE / `channelInactive` 异常。这是“修复前有异常，修复后新产物复验未再观察到”，不是“旧异常无害”。

开始时 Git HEAD 为 `a53686e7f97f93861cfb693522eef401379f02d4`，但生产修改尚在工作区，**不能仅用 HEAD 代表本次产物**。本次开始及最终复查的 `transport-netty/src/main/java/live/noumifuurinn/exporter/MinecraftPortMetricsEndpoint.java` SHA-256 均为 `5d927263b7b4d14427ac02c634323b3353e3f50211de64836b28aaa40d328b34`。所有产物绑定下表新 JAR SHA，12 个均不同于旧轮。前述两个 factory 的并发变化是注释，父任务已在代表目标 rebuild 证明字节相同；本轮又全部重建，**不再保留 factory 源码未构建的当前告警**。

### 命令与测试

与前述执行方法使用相同完整 JDK 环境、工作目录、目标和 Java 映射；唯一日志目录改为 `build/verification-2.5.0-final/`，未覆盖旧 `build/verification-2.5.0/` 日志。每个 build/smoke 外层 timeout 650 秒，smoke 内层 600 秒，所有 build 使用 `--max-workers=2`；通过 `multi_tool_use.parallel` 每批两个目标，本组最多两个服务器 JVM，没有与 NeoForge 组混跑目标。

```bash
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs \
  -Ptarget=<target> -PcoreTestJavaVersion=<java> build --max-workers=2 \
  > forge-exporter/build/verification-2.5.0-final/<target>.build.log 2>&1

env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/smoke-server.mjs \
  --target <target> --reuse-minecraft-port --skip-install --force-gc \
  --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 600 \
  > forge-exporter/build/verification-2.5.0-final/<target>.reuse.log 2>&1
```

1.16.5、1.20.1 default 使用同环境和参数，省略 `--reuse-minecraft-port`，输出各自 `.default.log`。仅在 `build/smoke/<target>/server` 启动，仅读取既有接受的 EULA 供 harness 复制，不修改真实 `run` 或源 EULA。

实际游戏 Java：1.16.5 为 J8 `1.8.0_504-b01`；1.17.1 为 J16 `16.0.2+7`；其余十个目标为 J17 `17.0.20.1+1`，与 `coreTestJavaVersion` 8/16/17 对应。Gradle 使用 J21，J25 只传入环境而未用于 Forge 游戏运行。

每目标本轮 XML 汇总 **core 29 / transport-netty 32**；十个 J17 目标另有 **transport-jetty 14**，J8/J16 不构建 Jetty。全部 failures/errors/skipped 为 0，报告路径仍为 `build/<target>/shared/<module>/test-results/test/TEST-*.xml`，不是借用 Neo 组结果。逐目标 `verifyArchive` 实际执行且输出 `Verified installable archive`；AT 与对应 legacy/SRG 源逐字节一致，原始 `io/netty/**/*.class` 为 0，私有 `HttpServerCodec` 存在。审计记录保留 `testCounts`、AT 原文及全部 checks。

### 新产物与固定结果

每行完整 SHA 均为 **current = evidence = installed = result.jarSha256**，也核对 `.reuse.log` / `.default.log` JSON 与固定 `result.json` 完全相同。current/installed 路径模式同旧轮，evidence 为下列固定目录内同名 2.5.0 JAR；默认运行之后再次核对全部 14 行。表中测试顺序为 core / Netty / Jetty。

| 目标 / 模式 | Java / 测试数 | 固定 result.json | 四份一致的完整 SHA-256 | 结果 |
| --- | --- | --- | --- | --- |
| forge-1.16.5 reuse | 8 / 29/32/- | [12-42-34.347Z](../build/smoke/forge-1.16.5/runs/2026-09-06T12-42-34.347Z/result.json) | `2a476e114658908f40837bc60475e986cf3d95e32d1dd74024fd845425c6442c` | verified / stop 0 |
| forge-1.17.1 reuse | 16 / 29/32/- | [12-42-34.347Z](../build/smoke/forge-1.17.1/runs/2026-09-06T12-42-34.347Z/result.json) | `eaa501d4c09247747bfc8193ba44ce58590a929ba9a20aff0994aac5e5c3c107` | verified / stop 0 |
| forge-1.18 reuse | 17 / 29/32/14 | [12-47-22.456Z](../build/smoke/forge-1.18/runs/2026-09-06T12-47-22.456Z/result.json) | `a718afdc0ee5d1d13865e7649de1a91c96e85f882d397a9e9df4d33d82b51aff` | verified / stop 0 |
| forge-1.18.1 reuse | 17 / 29/32/14 | [12-47-22.442Z](../build/smoke/forge-1.18.1/runs/2026-09-06T12-47-22.442Z/result.json) | `8a53d8436b23e24cd6023f6413208b2adc27c96de06cc67c34703c882905a531` | verified / stop 0 |
| forge-1.18.2 reuse | 17 / 29/32/14 | [12-50-55.709Z](../build/smoke/forge-1.18.2/runs/2026-09-06T12-50-55.709Z/result.json) | `a3e1d7e2292874f39d6be4b993ea418e2ca5810804fdae6d52f72778d1d3a0d0` | verified / stop 0 |
| forge-1.19 reuse | 17 / 29/32/14 | [12-50-55.714Z](../build/smoke/forge-1.19/runs/2026-09-06T12-50-55.714Z/result.json) | `902dab934308880718d12af0cbf04766aa8f01a6e08b1f3b0fe582ac9a253bb6` | verified / stop 0 |
| forge-1.19.1 reuse | 17 / 29/32/14 | [12-53-45.317Z](../build/smoke/forge-1.19.1/runs/2026-09-06T12-53-45.317Z/result.json) | `a2af8c00b62279369bab85dd522c880ac9c0967be5862a94b8765a6a8c07c19e` | verified / stop 0 |
| forge-1.19.2 reuse | 17 / 29/32/14 | [12-53-45.317Z](../build/smoke/forge-1.19.2/runs/2026-09-06T12-53-45.317Z/result.json) | `31d19fece953c1c0307d1bc5bd4500ca3004868307609e0316e5cebf61369c84` | verified / stop 0 |
| forge-1.19.3 reuse | 17 / 29/32/14 | [12-56-53.970Z](../build/smoke/forge-1.19.3/runs/2026-09-06T12-56-53.970Z/result.json) | `149597240f8efffebbbb5d54ece5e8138f0db7c6e0ad6b524560d53de91b0e89` | verified / stop 0 |
| forge-1.19.4 reuse | 17 / 29/32/14 | [12-56-53.985Z](../build/smoke/forge-1.19.4/runs/2026-09-06T12-56-53.985Z/result.json) | `a37be5700d885342b9cbf68243f84abe3ae3d1e1d5e390bbc0e1a14f65185015` | verified / stop 0 |
| forge-1.20 reuse | 17 / 29/32/14 | [12-59-20.172Z](../build/smoke/forge-1.20/runs/2026-09-06T12-59-20.172Z/result.json) | `007b34ab5bcbd2feba8ce67f4bf42d70b2e528b6ca02146a0bbca05bf2b4f506` | verified / stop 0 |
| forge-1.20.1 reuse | 17 / 29/32/14 | [12-59-20.180Z](../build/smoke/forge-1.20.1/runs/2026-09-06T12-59-20.180Z/result.json) | `4570e8a569526269c1243d7ea21cbb3fb067c19a984e070965068c8309f643a6` | verified / stop 0 |
| forge-1.16.5 default | 8 / 同上构建 | [13-00-37.413Z](../build/smoke/forge-1.16.5/runs/2026-09-06T13-00-37.413Z/result.json) | `2a476e114658908f40837bc60475e986cf3d95e32d1dd74024fd845425c6442c` | verified / stop 0 |
| forge-1.20.1 default | 17 / 同上构建 | [13-00-37.420Z](../build/smoke/forge-1.20.1/runs/2026-09-06T13-00-37.420Z/result.json) | `4570e8a569526269c1243d7ea21cbb3fb067c19a984e070965068c8309f643a6` | verified / stop 0 |

### 行为与端口复查

本轮每条 reuse 都重新验证前述“逐行行为检查”的完整项目：八种 MC 指标、JVM、公共标签、tick、GC 增长、entities reload、九阶段 Status/Pong、分片握手及 HTTP、404/405、两种服务端主动 idle close、共享/独立/禁用/恢复及七阶段配置端口关闭。每条 default 验证其适用的全部项目及三阶段 Status/Pong。14 条 `noExporterClassloaderErrors=true`、`gracefulStop=true`、`portsClosed=true`，`timedOut=false`、`interrupted=false`、`forcedPids=[]`、`remainingOwnedProcesses=0`、`completed=true`。

| 目标 / 模式 | game / metrics / configured | GC 前 → 后 | Status/Pong | G / 空连接关闭 ms | 全部 checks / 端口复查 |
| --- | --- | --- | --- | --- | --- |
| forge-1.16.5 reuse | 35029 / 35029 / 42103 | 1 → 3 | 9/9 | 5018.87 / 5004.37 | 通过 / 全关闭 |
| forge-1.17.1 reuse | 40171 / 40171 / 33491 | 12 → 13 | 9/9 | 5005.74 / 5002.51 | 通过 / 全关闭 |
| forge-1.18 reuse | 39383 / 39383 / 32855 | 1 → 2 | 9/9 | 5008.51 / 5003.41 | 通过 / 全关闭 |
| forge-1.18.1 reuse | 43859 / 43859 / 33801 | 0 → 1 | 9/9 | 5003.96 / 5004.94 | 通过 / 全关闭 |
| forge-1.18.2 reuse | 45703 / 45703 / 41275 | 0 → 1 | 9/9 | 5009.27 / 5003.31 | 通过 / 全关闭 |
| forge-1.19 reuse | 46607 / 46607 / 46579 | 5 → 6 | 9/9 | 5013.25 / 5002.04 | 通过 / 全关闭 |
| forge-1.19.1 reuse | 34771 / 34771 / 38071 | 3 → 4 | 9/9 | 5002.18 / 5001.19 | 通过 / 全关闭 |
| forge-1.19.2 reuse | 41637 / 41637 / 34525 | 1 → 2 | 9/9 | 5003.91 / 5001.38 | 通过 / 全关闭 |
| forge-1.19.3 reuse | 34273 / 34273 / 37017 | 2 → 3 | 9/9 | 5002.38 / 5001.17 | 通过 / 全关闭 |
| forge-1.19.4 reuse | 37679 / 37679 / 33201 | 1 → 2 | 9/9 | 5002.17 / 5001.28 | 通过 / 全关闭 |
| forge-1.20 reuse | 43577 / 43577 / 38357 | 3 → 4 | 9/9 | 5002.14 / 5001.24 | 通过 / 全关闭 |
| forge-1.20.1 reuse | 44995 / 44995 / 40241 | 1 → 2 | 9/9 | 5001.35 / 5001.05 | 通过 / 全关闭 |
| forge-1.16.5 default | 42385 / 46607 / 46607 | 0 → 2 | 3/3 | 不适用 | 通过 / 全关闭 |
| forge-1.20.1 default | 45343 / 32823 / 32823 | 1 → 2 | 3/3 | 不适用 | 通过 / 全关闭 |

### 日志扫描与仍有的限制

主动扫描本轮 12 个 build、14 个 `server.log` 及所有存在的 `debug.log`，除 harness 的 exporterClassloader 检查外，额外检查 `NullPointerException`、`channelInactive`、`NoSuchMethod`、`NoSuchFieldError`、`IllegalAccessError`、exporter 类加载失败及 AT 错误，并复核 ERROR/Exception/WARN 候选上下文。**本轮无 NPE / channelInactive 异常、无 exporterClassloader / NoSuchMethod / AT 错误，未发现本模组相关异常。** `runtimeWarnings` 的截断限制仍在，结论不依赖它。

本轮仍保留非故障提示：SLF4J 无 provider/NOP、精简配置补默认值、Forge 自带 language/fmlcore JAR 缺少 mods.toml、assets union schema、teleport 歧义、非交互终端和 Gradle 弃用提示。部分 debug 中还有游戏自带 `io.netty.util.internal.PlatformDependent0` 对 JDK 反射能力的 DEBUG 探测堆栈（`UnsupportedOperationException` / `IllegalAccessException`），及 Forge 资源缓存对不存在 `/assets`、`/data/realms` 目录的 DEBUG `NoSuchFileException`；上下文属于游戏/Forge 初始化，不是 exporter 异常或 AT 失败。1.17.1、1.18、1.18.1 本次未生成独立 `debug.log`，扫描记录明确 `absent=true`，未将缺失文件写成已扫描。

**游戏协议仍仅覆盖服务列表 Status/Ping，没有真实玩家认证 Login、登录后移动或世界交互。** 14 次网络日志均明确 epoll，本轮不代表 NIO、其他 OS/native、第三方整合包、动态新增 listener、生产网络压力、真实世界持久化覆盖。旧轮“未覆盖范围”的其余边界继续适用；修复及本轮复验不扩大这些承诺。

### 最终审计与所有权

最终独立 TCP 复查覆盖全部 14 条记录的 game/metrics/configured 端口，共 **27 个不同端口，全部 `ECONNREFUSED`**；46607 在两个不同时段的运行中被重新分配，因此不是 28 个不同端口。12 个 Forge 锁全部不存在，`/proc` 扫描未发现本组 scratch 服务端或对应 build/smoke 残留，未强杀进程、未删除他组锁。

本组只更新本文件，辅助文件全部位于 `build/verification-2.5.0-final/`。tracked 基线最终发现仅 `README.md` 被外部并发更新，本组没有编辑或回退它；其余原有 tracked 文件与开始基线一致，生命周期源码 SHA 也未变化。这不是生产源码未重建警告。没有修改真实 `run` 或源 EULA，没有 commit/push，没有修改 harness 或生产代码。

本地固定辅助证据：

- [最终 14 行独立审计](../build/verification-2.5.0-final/forge-final-audit.log)，各行均有固定 recordDir、新 SHA、Java、端口关闭与 GC。
- [全部端口、进程、锁与基线复查](../build/verification-2.5.0-final/forge-cleanup.json)，包含 27 个端口逐项记录、14 条 stop/cleanup 和 README 并发变化。
- [开始基线](../build/verification-2.5.0-final/forge-baseline.json)，包含 HEAD、tracked 文件哈希及生命周期源码 SHA。
- `build/verification-2.5.0-final/<target>.<reuse|default>.audit.json`：四份哈希、全部 checks、测试汇总、AT、清理；对应 `.scan.json` 保存未截断的扫描候选及行号。
- [独立审计器](../build/verification-2.5.0-final/forge-audit.mjs) 与 [清理审计器](../build/verification-2.5.0-final/forge-cleanup.mjs) 仅为 scratch 辅助脚本。初次 XML 汇总因没有 Ruby 失败，已改用 Python 标准 XML 解析器；初次清理的全 tracked 不变断言发现 README 并发更新，已保留并明确区别文档变化与生产变化。两者不是 build/smoke 失败，也没有用重跑服务端掩盖异常。
