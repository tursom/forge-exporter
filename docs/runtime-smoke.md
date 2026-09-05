# 已安装独立服务器的运行时冒烟测试

## 范围与调用方式

`tools/smoke-server.mjs` 安装官方独立服务器并运行最终依赖打包的发行 JAR，而非 Gradle 开发映射环境。它读取 `gradle/targets.json`，不会构建或修改生产源码。

要求：Linux、Node.js 18+（全局 `fetch`）、`curl`、`unzip`，以及 JDK 8、17 和 21。Java 根据每个目标的 JSON 选择，依次使用 `JAVA_HOME_<major>_X64`、`JAVA<major>_HOME`，最后回退到 `/usr/lib/jvm/java-<major>-openjdk`。归档检查和强制 GC 使用同一 JDK 的 `jar` 和 `jcmd` 工具。

在仓库根目录运行：

```sh
node tools/smoke-server.mjs --target forge-1.16.5 --eula-file run/eula.txt
node tools/smoke-server.mjs --all --eula-file run/eula.txt
node tools/smoke-server.mjs --target forge-1.20.1 --eula-file run/eula.txt --force-gc
```

EULA 参数为必填项，即使只执行安装也不例外。文件必须已包含一条明确的 `eula=true` 设置。测试工具按原始字节复制文件，不会新建接受声明，也不会修改提供的文件。这些测试使用了 `run/eula.txt` 中已有的接受声明。

选项：

- 重复指定 `--target NAME`，或使用 `--all`，按顺序运行当前 JSON 矩阵中的目标。
- `--install-only` 下载并运行 `java -jar <official-installer> --installServer`，随后停止，不启动 Minecraft。这允许在产物构建完成前进行安装。
- `--skip-install` 要求已存在与官方安装器 URL 匹配的完整缓存安装。
- `--jar PATH` 为单个目标显式选择一个产物。否则唯一候选项是 `build/<target>/libs/forgeexporter-<current mod_version>-<target>.jar`。不使用通配匹配、最新文件回退或精简 JAR 回退。
- `--timeout SECONDS` 限制每个目标的总耗时，包括安装（默认 1200 秒）。批次总时限为目标数乘以该限制，再加上短暂清理时间。启动、指标、重载、HTTP 请求和停止阶段还各有更短的时限。
- `--force-gc` 调用所选 JDK 的 `jcmd <owned-server-pid> GC.run`，并要求重载前 `mc_jvm_gc_pause_seconds_count` 的总和高于命令执行前的值；前后两个计数都会记录。

测试工具在检查和安装前为所选产物创建快照；因此，即使构建过程替换了原始文件，其 SHA-256 仍准确描述实际启动的字节。它检查加载器元数据、入口点、核心运行时以及经过包名重定位的 Micrometer 类，并拒绝开发版/精简归档。调用者仍需事先构建最终生产产物，并在需要时完成重混淆。

## 隔离与断言

运行时只写入 `build/smoke/<target>`。该路径已由 git 忽略。每个目标具有独占锁、缓存的 `server/` 安装，以及带时间戳的 `runs/<timestamp>/` 证据目录。冒烟测试之间可以复用临时世界；`run/world`、现有服务器配置和活动服务均不受影响。请勿将有价值的文件放入测试工具管理的临时目录。

Minecraft 和 HTTP 均绑定到 `127.0.0.1`，使用各自动态分配的不同端口。RCON 和 query 被禁用，在线模式保持启用，最终测试工具还禁用了 Forge/NeoForge 独立服务器的局域网广播。安装器及常规加载器/身份验证 HTTPS 请求仍会访问网络；这不是出站网络沙箱。临时端口预留会在 Java 绑定前释放，因此竞争进程可能造成启动失败，但失败会受到超时限制。

临时 `server.properties` 设置 `sync-chunk-writes=false`。使用默认的同步区域写入时，此宿主在 Minecraft `RegionFile` 写入过程中超过了 45 秒停机时限。线程转储显示的是 `FileDispatcherImpl.pwrite0` 和服务端线程等待区块刷写的 future，而非 exporter 锁。异步区块写入使相同 JAR 能够正常停止。此临时设置不是生产持久性建议，同步写入下的停机行为尚未验证。

一次通过验证的运行会检查以下全部内容：

1. 安装后的生产服务器报告 `Done (...)!`。
2. HTTP `GET /metrics` 返回 `mc_tps`、`mc_entities`、`mc_loaded_chunks`、`mc_players_world`、全部四个 `mc_tick_duration_{average,min,max,median}` 仪表指标、`mc_jvm_memory_used_bytes` 和 `mc_jvm_threads_live_threads` 的样本。
3. 每个初始指标样本都保留非空公共标签 `server="smoke-<target>"`；tick 样本为有限值，平均 tick 耗时在启动后变为正数。
4. 仅将 `meters.entities` 修改为 false 后，其样本消失，而 TPS 和区块指标仍保留。恢复为 true 后，实体样本重新出现。
5. 通过 Java 标准输入发送 `stop`；Java 以退出码零退出，两个监听端口均关闭。
6. 完整服务器日志中没有与 exporter 相关的 `ClassNotFoundException`。使用 `--force-gc` 时，显式回收后 GC 暂停计数器增加。

失败时只终止测试工具所属的子进程组，等待子进程结束，并写入 JSON 失败记录。如果阶段超时允许，会在清理前向仍存活的 Java 进程发送诊断用 `SIGQUIT`，获取线程转储。成功运行后不会留下运行中的服务器。`result.json` 包含目标元数据、完整 Java 版本、安装器 URL/哈希、原始产物路径/版本/哈希、启动参数、端口、各项检查以及捕获的警告行。日志、产物副本及 Prometheus 响应保存在被忽略的证据目录中。`verified` 表示断言通过，**不表示**日志中没有警告或错误。

## 最新最终验证：2.3.0

**全部八个重新构建的最终产物均于 2026-09-05，11:03:40 至 11:05:35 UTC 通过。**这是当前证据表；下方更早的运行已被取代，仅保留为历史记录。产物版本为 `2.3.0`，根据目标矩阵使用 Java 8u504、17.0.20.1+1 或 21.0.12.1+1。

执行前，`node --check forge-exporter/tools/smoke-server.mjs` 已通过。
完整的 `--all` 矩阵分为以下两个并发组，每组顺序执行四个目标，最多同时运行两个服务器 JVM，每目标截止时限为 300 秒，每组工具超时为 600 秒。命令从 `/root/dev/mc` 运行，使用现有安装器/世界以及用户已接受的 EULA：

```sh
node forge-exporter/tools/smoke-server.mjs --target forge-1.16.5 --target forge-1.18.2 --target forge-1.19.2 --target forge-1.20.1 --skip-install --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 300
node forge-exporter/tools/smoke-server.mjs --target neoforge-1.20.4 --target neoforge-1.21.1 --target neoforge-1.21.8 --target neoforge-1.21.11 --skip-install --force-gc --eula-file /root/dev/mc/forge-exporter/run/eula.txt --timeout 300
```

每一项都通过了启动、Minecraft/JVM 指标、有限且为正的 tick 数据、非空公共标签、强制 GC 计数器增加、实体指标关闭/开启重载、退出码零，以及游戏/指标端口关闭检查。没有目标超时或被中断。证据链接指向 `result.json`；每个目录还包含 `server.log`、`debug.log`、实际使用的 JAR、`metrics.prom`、`metrics-gc.prom`、`metrics-off.prom` 和 `metrics-on.prom`。

| 目标 | 加载器 | Java | GC 计数：之前 -> 之后 | 结果 / 证据 |
| --- | --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 | 0 -> 2 | [通过](../build/smoke/forge-1.16.5/runs/2026-09-05T11-03-40.103Z/result.json) |
| forge-1.18.2 | 40.3.12 | 17 | 0 -> 1 | [通过](../build/smoke/forge-1.18.2/runs/2026-09-05T11-04-11.321Z/result.json) |
| forge-1.19.2 | 43.5.2 | 17 | 1 -> 2 | [通过](../build/smoke/forge-1.19.2/runs/2026-09-05T11-04-55.139Z/result.json) |
| forge-1.20.1 | 47.4.23 | 17 | 0 -> 2 | [通过](../build/smoke/forge-1.20.1/runs/2026-09-05T11-05-15.346Z/result.json) |
| neoforge-1.20.4 | 20.4.251 | 17 | 1 -> 2 | [通过](../build/smoke/neoforge-1.20.4/runs/2026-09-05T11-03-40.108Z/result.json) |
| neoforge-1.21.1 | 21.1.249 | 21 | 0 -> 2 | [通过](../build/smoke/neoforge-1.21.1/runs/2026-09-05T11-04-11.643Z/result.json) |
| neoforge-1.21.8 | 21.8.54 | 21 | 0 -> 1 | [通过](../build/smoke/neoforge-1.21.8/runs/2026-09-05T11-04-45.086Z/result.json) |
| neoforge-1.21.11 | 21.11.45 | 21 | 1 -> 2 | [通过](../build/smoke/neoforge-1.21.11/runs/2026-09-05T11-05-04.573Z/result.json) |

### 最终 SHA-256 标识

运行后的对比确认，**8/8 个目标**的 `result.json.jarSha256`、证据快照、已安装的 `server/mods` JAR，以及当前最终的 `build/<target>/libs/forgeexporter-2.3.0-<target>.jar` 完全一致。

```text
f9e53d901d5ed49c135ca223881a7aacf65ed3d08dc2c8c757aa5d0e8d37d538  forge-1.16.5
a8f0dd952a73d85660eb2a25447dee23deddf414f3b50c520b610a96d58f9334  forge-1.18.2
8fd3263fc350777b0fbf352636715a7e7fd08d773c75385aab8df5b080a8d762  forge-1.19.2
247fdea8cb4010ecd6a5788b0bae5a9e0588520a53175d4281907af122e66c72  forge-1.20.1
40025c240b84c4c811a69c13ead158d99912e85d65682dd0cd89783811601433  neoforge-1.20.4
a88230951aaa8aeae40313fdac92934573e04ef083b485f840cd80b4911e281b  neoforge-1.21.1
de7e01ba276feba406f38685240b49aab85cef17d15e524b07419ca981de748c  neoforge-1.21.8
afca1cd5428439a344e879aa27d05075eee8497e8ce12eaf58dad6015188bb05  neoforge-1.21.11
```

### 当前发现

- 扫描完整的最终 `server.log` 和 `debug.log` 后确认，**全部八个目标均无与 exporter 相关的 `ClassNotFoundException` 或 `NoClassDefFoundError`**。八次强制 GC 探测均使计数器增加；对于这些产物字节，先前的 Forge GC 类加载器诊断问题已解决。
- 全部四个最终 Forge JAR 均包含可解析的 `pack.mcmeta`，数据/资源格式对分别为 6/6、9/8、10/9 和 15/15。八组最终日志中均**未出现缺少包元数据/数据包的警告**。
- **NeoForge 1.21.11 仍有外部 Netty/Log4j 诊断信息：**`Appender DebugFile` 遇到与 `io.netty.channel.kqueue.Native` 相关的 `NoClassDefFoundError`（`Only supported on OSX/BSD`）。堆栈位于加载器/Minecraft/Netty 日志代码中，而非 exporter 代码。未运行无模组基线；启动、指标、重载和停机仍全部通过。见[最终服务器日志](../build/smoke/neoforge-1.21.11/runs/2026-09-05T11-05-04.573Z/server.log)。
- Forge 1.20.1 记录了 Mojang Yggdrasil 公钥获取失败，原因是 `SSLHandshakeException: Remote host terminated the handshake`。这没有阻止此次冒烟测试通过；未测试已连接玩家的身份验证。见[最终服务器日志](../build/smoke/forge-1.20.1/runs/2026-09-05T11-05-15.346Z/server.log)。
- 全部七个 Java 17/21 目标中，包名重定位后的 SLF4J 均报告没有提供者，并选择 NOP 日志。端点功能通过，但包名重定位后的 Jetty 日志仍不可用。常规加载器/配置警告也仍存在；通过不表示日志无警告。
- 独立的运行后探测确认，**记录的全部 16 个端口均已关闭**，没有 Java/jcmd 或冒烟测试运行器进程，也没有 `build/smoke/<target>/lock` 文件。该次验证未修改生产源码、冒烟测试运行器、README 或其他受跟踪文件，仅更新了本文档。

## 历史已验证产物（已被取代）

保留以下较早的结果和哈希用于追溯，它们不代表当前最终产物的标识。

已安装运行时的执行日期为 2026-09-05；所有项均使用模组版本 **2.3.0**。Java 版本按目标分别为 8u504、17.0.20.1+1 和 21.0.12.1+1。全部八个目标都通过了启动、指标、正 tick 耗时、关闭/开启重载、退出码零及端口关闭检查。还在 Forge 1.16.5、Forge 1.20.1 和 NeoForge 1.21.11 上验证了 GC 探测，每个目标都暴露了正的 major GC 暂停计数。

以下证据路径相对于 `build/smoke/<target>/runs/`。

| 目标 | 加载器 | Java | 已验证证据目录 |
| --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 | `2026-09-05T10-54-13.345Z` |
| forge-1.18.2 | 40.3.12 | 17 | `2026-09-05T10-43-49.045Z` |
| forge-1.19.2 | 43.5.2 | 17 | `2026-09-05T10-48-36.473Z` |
| forge-1.20.1 | 47.4.23 | 17 | `2026-09-05T10-54-13.356Z` |
| neoforge-1.20.4 | 20.4.251 | 17 | `2026-09-05T10-43-49.039Z` |
| neoforge-1.21.1 | 21.1.249 | 21 | `2026-09-05T10-46-09.787Z` |
| neoforge-1.21.8 | 21.8.54 | 21 | `2026-09-05T10-44-51.753Z` |
| neoforge-1.21.11 | 21.11.45 | 21 | `2026-09-05T10-50-21.771Z` |

精确文件名为 `forgeexporter-2.3.0-<target>.jar`：

```text
d5d037e4b1f073554640efccb564ac6d648432122dea347850ed35f97e7de7d6  forge-1.16.5
d6d0a538e3fdd6302b53d40bb78748e11cd342188f285d52e5f3215c0a5ddaa7  forge-1.18.2
1bcaf2396c5c2d322361d59bc72c6805460e377da3144085d57e3b351f2d855e  forge-1.19.2
c15faed246a1d549248b21d2a343b5a1772e22216ecb7e21493e41e1e0038a12  forge-1.20.1
eb3121ff755e95aca6021a511f99df3325068a4b5c109b78d3525fe8136c8299  neoforge-1.20.4
5b361b6879cd379f6788c50ed804ec57d3a6d11958cb5d628e9cf2ea24581659  neoforge-1.21.1
aab942b84c3a9be7850826e507b15cb5917f9b6cb4b481566202e72e9e30647f  neoforge-1.21.8
745c3e5202e834c1136ddcacfa26f2a13914e36ee0ab9b29f2924ef300847210  neoforge-1.21.11
```

一次初步 NeoForge 1.20.4 运行使用了显式选择的版本 `1.20-2.2`，SHA-256 为 `c4baf35241a3f1c1de5ec0e828e0191d83112f78dc161f911f3c9640ca6c6ecd`。它完成了启动/指标阶段，但没有完成早期测试工具的重载流程。它已被上方验证通过的 2.3.0 运行取代，不计为完整通过。

## 历史诊断（已在最终构建中解决）

冒烟测试工作本身未修改生产代码。在较早的执行过程中，生产代码维护者加入 GC 计时器预热后重新构建了 Forge 1.16.5 和 1.20.1；历史表记录的是这些经过重新测试的中间产物字节。它们此前通过的 2.3.0 哈希分别为 `0fd7a8230e8efe0df44c684f7c6d37f22c8aa2cc1f0c17f1741be288b08215a5` 和 `7286c97f0dd6cef943931ebc2ad06233ed396cb1f85b418f0fc028b5e85d530b`。随后全部八个目标均重新构建，并在上方最新最终表中完成验证。

- 较早的 Forge 1.18.2、1.19.2 和 1.20.1 构建记录了包名重定位后的 Micrometer 类加载器错误。`Notification Thread` 进入 `JvmGcMetrics$GcMetricsNotificationListener.handleNotification`，延迟加载计时器类，而 Forge `EventSubclassTransformer` 尝试通过应用上下文类加载器解析父类。日志提到了 `AbstractTimerBuilder`、`NoopMeter`、`AbstractTimer` 和 `AbstractMeter`，这些类均存在于依赖打包归档中。见 Forge 1.20.1 的 `2026-09-05T10-50-21.760Z/server.log` 和 Forge 1.18.2 的 `2026-09-05T10-43-49.045Z/server.log`。这些是类加载器上下文诊断信息，并非缺失 JAR 的诊断。最终八目标运行没有此类错误，并验证了所有目标的 GC 计数器均增加。
- 较早的 Forge 产物缺少 `pack.mcmeta`，产生了提及 `forgeexporter` 的缺失元数据/数据包警告。最终四个 Forge 产物均已恢复元数据，且未产生任何此类警告。这已不再是尚未解决的打包限制。

## 失败尝试与未执行项

对于上述最终哈希，最新最终运行所要求的冒烟断言**没有尚未解决的失败目标**。较早的失败尝试记录仍保留在临时目录中供诊断：

- 归档列表检查最初只检查了被截断的内存日志尾部。测试工具现在读取完整归档日志；生产类实际存在。
- 首次 Java 8 抓取发生在第一个已测量 tick 之前，读到了零 tick 耗时。测试工具现在会等待耗时变为正数。
- 同步区块写入导致停机超时；临时环境通过上文所述设置解决。
- NightConfig 3.6.4 的 `FileWatcher$WatcherThread` 会忽略合并计数大于一的 `ENTRY_MODIFY` 事件，也忽略替换/重命名事件。先写入再截断的编辑方式导致 Forge 1.19.2/1.20.1 漏掉重载。对已安装加载器依赖的反汇编确认了这一行为。最终测试工具采用一次原地写入，不截断文件，并对恢复的 `true` 值填充空白以避免缩短文件。随后相同产物哈希通过了两个方向的重载。使用原子替换的编辑器在这些旧加载器上仍可能漏掉重载。
- Forge 1.19.2 出现过一次临时安装器下载 TLS 错误（`curl` 退出码 35）。重试同一官方 URL 后成功；下载现在使用有次数限制的重试，包括传输错误。

CLI 安全检查也已通过：缺少 EULA 参数、文件中没有明确接受声明，以及显式选择精简 JAR 的情况均被拒绝；一秒的整个目标超时会终止并回收测试工具所属的 Java 进程。这些有意的负向运行不属于生产目标覆盖失败。`node --check
tools/smoke-server.mjs` 通过。

未执行：已连接玩家的登录/退出和保留（包括即时事件更新）、启动失败后的重载恢复、Java 8 HTTP 饱和/边界测试、自定义维度、Unix 套接字传输、客户端加载、多人/负载或长时间稳定性测试、全部可能的指标/配置开关组合、无模组基线，以及同步世界写入下的生产持久性。短时独立服务器冒烟测试不具备这些覆盖。任何重新构建后字节发生变化的产物都需要重新运行；单凭版本字符串不能标识证据。
