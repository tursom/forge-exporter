# Forge Exporter

为 Prometheus 提供服务端 Minecraft 指标，采用共享监控核心和针对不同版本的 Forge / NeoForge 适配器。客户端无需安装此模组。

## 构建目标

每个目标都会生成独立的 JAR。请勿安装为其他 Minecraft 版本或加载器构建的 JAR。加载器的精确固定版本记录在 `gradle/targets.json` 中；模组元数据中的版本范围有意限制为所选 Minecraft 发行版，而非未经测试的一系列发行版。

当前开发版本为 `2.5.0`，新增默认关闭的 Minecraft TCP 端口复用，见下文配置及 [本轮验证记录](docs/minecraft-port-reuse-validation.md)。构建矩阵延续 `2.4.0` 的 33 个 Minecraft 正式版本：12 个 Forge 目标和 21 个 NeoForge 目标。其中 25 个使用稳定版加载器，8 个只能使用上游提供的 Beta 版 NeoForge。

| 加载器状态 | Minecraft 版本 | 服务端 Java |
| --- | --- | --- |
| Forge 稳定版 | 1.16.5 | 8 |
| Forge 稳定版 | 1.17.1 | 16 |
| Forge 稳定版 | 1.18、1.18.1、1.18.2、1.19、1.19.1、1.19.2、1.19.3、1.19.4、1.20、1.20.1 | 17 |
| NeoForge 稳定版 | 1.20.2、1.20.4 | 17 |
| NeoForge Beta | 1.20.3 | 17 |
| NeoForge 稳定版 | 1.20.6、1.21、1.21.1、1.21.3、1.21.4、1.21.5、1.21.8、1.21.10、1.21.11 | 21 |
| NeoForge Beta | 1.20.5、1.21.2、1.21.6、1.21.7、1.21.9 | 21 |
| NeoForge 稳定版 | 26.1.2、26.2 | 25 |
| NeoForge Beta | 26.1、26.1.1 | 25 |

Beta 指加载器状态，不是 Minecraft 快照。即使构建和冒烟通过，也不代表这些上游 Beta 加载器具有稳定版保证；生产部署优先选择稳定版行。矩阵不包含游戏快照、预发布版或没有对应 Forge 发行物的 Minecraft 1.17。

`2.4.0` 的逐目标构建和运行验证记录见 [版本扩展验证](docs/version-expansion-validation.md)。**该版本 33 个目标均已构建通过，31 个通过完整装服验收；NeoForge 1.21 和 1.21.2 因上游配置监听线程问题，重载配置后正常停机受限，未计入完整通过。** `docs/validation.md` 与 `docs/runtime-smoke.md` 保留首批 `2.3.0` 的历史验证，不将旧哈希作为新产物的证明。

**NeoForge 1.21.5、1.21.6、1.21.7 的通过结果使用绝对世界路径启动参数。** 这些固定加载器使用的 NightConfig 3.8.2 存在相对路径原子写入错误。从服务端目录启动官方脚本时使用 `bash run.sh nogui --universe "$PWD/."`，末尾 `/.` 不要规范化掉。此写法仍使用同一世界；测试工具已自动应用。详细对照和限制见验证文档。

使用 JDK 21 运行构建进程，并按所选目标安装 Java 8、16、17、21 或 25 的完整 JDK。共享核心始终由 JDK 17 编译为 Java 8 字节码；游戏目标使用各自工具链。Gradle 可发现本地安装，也可通过 `JAVA_HOME_8_X64`、`JAVA_HOME_16_X64`、`JAVA_HOME_17_X64`、`JAVA_HOME_21_X64`、`JAVA_HOME_25_X64` 显式指定。非标准路径还可写入用户级 `~/.gradle/gradle.properties` 的 `org.gradle.java.installations.paths`。

```sh
# 统一入口需要 Node.js 18+，默认目标仍为 Forge 1.20.1
node tools/build.mjs build

# 按矩阵自动选择固定的 Gradle 8 或 Gradle 9
node tools/build.mjs -Ptarget=forge-1.17.1 build
node tools/build.mjs -Ptarget=neoforge-26.2 build

# 旧目标仍可直接使用原 Gradle 8 wrapper
bash gradlew -Ptarget=forge-1.16.5 build

# 无需下载 Minecraft / 加载器工具链即可测试监控功能
bash gradlew -Ptarget=core build
bash gradlew -Ptarget=core -PcoreTestJavaVersion=8 :core:test
node --test tools/*.test.mjs
```

26.x 使用独立 Gradle 9 wrapper，避免让只支持 Gradle 8 的 ForgeGradle 与 Java 25 构建共用一个不兼容运行器。两套运行器仍共享源码、构建矩阵和产物检查；选错运行器会在解析游戏插件之前报错并提示正确入口。

游戏目标的共享模块输出位于 `build/<target>/shared/`，因此不同目标可以并行构建而不争用核心编译文件或测试报告。独立 `core` 测试入口仍使用 `core/build/`、`transport-jetty/build/` 等原路径。同一目标不要重复并行构建。

将 `build/<target>/libs/forgeexporter-2.5.0-<target>.jar` 安装到服务端的 `mods/` 目录。
`devlibs/` 中的 JAR 和 `core/build/libs/` 中的 JAR 都不是可独立使用的模组。构建会验证可安装 JAR 包含经过包名重定位的监控依赖以及正确的加载器元数据。Forge 产物在依赖打包后执行重混淆。

CI 读取同一目标矩阵，并独立构建每个目标，同时在目标 Java 版本上运行共享核心测试。新增版本需要固定加载器版本、兼容的适配器以及成功的构建；只有同时验证服务端启动和指标抓取后，才能宣称该版本经过运行时测试。

## 配置

模组 ID 仍为 `forgeexporter`，通用配置文件仍为 `config/forgeexporter-common.toml`。现有前缀、标签和指标配置键保持不变。
配置重载会在服务端线程上重启 exporter，关闭旧监听器和注册表，同时重置滚动 tick 数据及离线玩家数据。

```toml
prefix = "mc."

[tags]
server = "survival"

[prometheus]
enabled = true
reuseMinecraftPort = false
host = "127.0.0.1"
port = 9225
unixSocketPath = ""

[meters]
processor = true
gc = true
entities = true
loadedChunks = true
memory = true
playerOnline = true
playersWorld = true
threads = true
tickDurationAverage = true
tickDurationMax = true
tickDurationMedian = true
tickDurationMin = true
tps = true
worldSize = true
```

历史默认绑定地址是 `0.0.0.0`，而不是上面示例中的回环地址。此端点没有身份验证；请通过绑定地址、防火墙或反向代理限制访问。唯一的端点是 `/metrics`。

### 复用游戏端口

设置 `prometheus.reuseMinecraftPort = true` 后，Prometheus 可直接抓取 `http://后端MC地址:游戏端口/metrics`，不再打开独立的 9225。默认 `false` 保持原行为；开关支持配置重载，且仅支持专用服务器。

**复用时绑定地址沿用 Minecraft，`prometheus.host` 和 `port` 不参与绑定。** 该模式无鉴权，应让 Prometheus 在可信内网访问后端，使用网络规则限制后端入口。mc-gateway 对外代理游戏并不自动转发后端指标，其自身 `/metrics` 也不受此开关影响。本次没有修改 mc-gateway。

`reuseMinecraftPort=true` 与非空 `unixSocketPath` 互斥。关闭 `prometheus.enabled` 会关闭监控端点，但不关闭游戏端口。复用模式支持 HTTP/1 GET/HEAD 和 gzip，每请求关闭连接，不支持 HTTPS、HTTP/2 或 WebSocket。资源限制、分流设计和测试方法见 [端口复用说明](docs/minecraft-port-reuse.md)。

Java 17/21/25 目标保留 Jetty TCP、gzip 和 Unix 域套接字支持。在 Java 8（Forge 1.16.5）和 Java 16（Forge 1.17.1）上，请将 `unixSocketPath` 留空并使用 TCP；在这两个目标上配置 Unix 套接字会产生明确的启动错误。在 Windows 上，现代传输实现会回退到 TCP，因为该传输实现不支持 Windows 上的 Unix 套接字。

Java 8/16 的 JDK TCP 传输实现为 JDK 的 `sun.net.httpserver.maxReqTime` 和 `sun.net.httpserver.maxRspTime` 提供十秒默认值，不覆盖运维人员的设置。这些属性属于特定实现，作用于整个 JVM，并在 JDK HTTP 服务器初始化时只读取一次。它们可能影响使用该服务器的其他模组；如果其他模组已先行初始化该服务器，exporter 再设置这些属性就太晚了。若要确保初始化时属性已存在，请添加：

```text
-Dsun.net.httpserver.maxReqTime=10 -Dsun.net.httpserver.maxRspTime=10
```

超时检查按周期执行，由 `sun.net.httpserver.timerMillis` 控制，因此十秒不是严格的实际时间截止期限。显式禁用这些超时的设置会予以保留。这些属性不会配置 Jetty 传输实现。

## 指标

Prometheus 会将指标名称中的点转换为下划线。因此，默认前缀会生成 `mc_tps`、`mc_loaded_chunks` 等名称。

| 内部名称 | 含义 / 标签 |
| --- | --- |
| `tps` | 对十个各含 40 tick 的样本求滚动平均值 |
| `tick.duration.average/min/max/median` | 最近 100 tick 的耗时，单位为纳秒 |
| `entities` | 已加载实体数，按 `world` 和 `mod` 命名空间区分 |
| `loaded.chunks` | 已加载区块数，按 `world` 和 `mod` 区分 |
| `players.world` | 玩家数，按 `world` 和 `mod` 区分 |
| `world.size` | 目录大小，单位为字节，按 `world` 和 `mod` 区分 |
| `player.online` | 每名玩家的 1/0 状态，带有 `name` 和 `uid` 标签 |

JVM 内存、GC、线程及处理器指标使用 Micrometer 现有的绑定器。
离线玩家的时间序列保留五分钟。任何能访问端点的人都能看到玩家名称和 UUID。

世界和玩家快照每 20 个服务端 tick 刷新一次。玩家登录和退出事件也会立即更新在线时间序列，包括持续时间短于快照间隔的会话。tick 耗时通过加载器的服务端 tick 开始/结束事件之间的时间差测量，不访问 Minecraft 私有的耗时数组。这不包含外层 tick 循环的开销，可能与旧版 exporter 的读数略有不同。启动阶段的耗时样本以零填充，与此前 100 tick 窗口的行为一致。TPS 统计观测到的服务端循环回调次数，而非 freeze、step、sprint 或自定义 tick 速率命令下的有效模拟 tick 数。

游戏对象只在服务端线程上读取。HTTP 读取脱离游戏对象的快照；世界大小的磁盘扫描在抓取期间执行，不在服务端线程上执行。对于每次抓取都扫描代价过高的大型世界，请禁用 `worldSize`。

## 运行时冒烟测试

在 Linux 上，需要 Node.js 18+、`curl`、`unzip` 以及完整 JDK（包括 `jcmd`）：

```sh
node tools/smoke-server.mjs --target forge-1.20.1 --eula-file run/eula.txt --force-gc
node tools/smoke-server.mjs --target forge-1.20.1 --reuse-minecraft-port --eula-file run/eula.txt --force-gc
node tools/smoke-server.mjs --all --eula-file run/eula.txt --skip-install --force-gc
```

EULA 文件必须已包含你的明确接受声明；测试工具不会自行接受条款。首次运行时请省略 `--skip-install`。测试工具使用对应版本的 `JAVA_HOME_<版本>_X64`（8、16、17、21、25），或 `JAVA<版本>_HOME`，并回退到 `/usr/lib/jvm/java-<version>-openjdk`。

`build/smoke/` 是保留的临时工作区。测试工具会覆盖测试服务器的模组和配置，使用回环监听器及有时间限制的子进程，并记录产物哈希、日志及抓取结果。切勿将生产世界或配置放在这里。临时服务器使用 `sync-chunk-writes=false`；这些测试不验证生产环境同步写入的持久性或停机耗时。

## 目录结构

- `core/`：兼容 Java 8 的指标、快照、生命周期和 TCP 传输实现；不导入 Minecraft 或加载器类。
- `adapter-tests/`：使用游戏及传输测试替身，对共享服务端适配器进行生命周期测试；真实加载器的链接兼容性由平台构建和冒烟测试检查。
- `transport-jetty/`：Java 17+ 传输实现，包含 Unix 套接字支持。
- `transport-netty/`：Java 8 兼容的游戏 TCP 端口复用、HTTP 分流与独立工作队列。
- `adapters/network/`、`adapters/access/`：类型化的游戏监听器访问和加载器专用 AT。
- `adapters/common/`：所有目标共用的服务端线程采样逻辑。
- `adapters/versioned/`：各发行版之间的 Minecraft 公共 API 差异。
- `adapters/templates/`：带类型的加载器事件/配置适配器，在构建时展开。
- `adapters/resources/`：加载器专用的元数据模板。
- `platform/`：单个选定的 Minecraft 构建，输出按目标隔离。
- `gradle/targets.json`：构建和 CI 矩阵，包含加载器发布状态与 Gradle 主版本。
- `gradle/wrapper/`、`gradle/wrapper-modern/`：独立固定的 Gradle 8/9 运行器。
- `tools/build.mjs`：选择运行器并原样转发 Gradle 参数的统一入口。
- `tools/targets.test.mjs`：矩阵、源码模板和已知版本分界的一致性检查。
- `tools/smoke-launch.mjs`：服务端实际启动参数及已验证的路径兼容处理，配有逐目标测试。

本轮扩展的一手来源及版本分界见 `docs/version-expansion-research.md`；首批实现研究保留在 `docs/multiversion-research.md`。
