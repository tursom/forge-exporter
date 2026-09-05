# Forge Exporter

为 Prometheus 提供服务端 Minecraft 指标，采用共享监控核心和针对不同版本的 Forge / NeoForge 适配器。客户端无需安装此模组。

## 构建目标

每个目标都会生成独立的 JAR。请勿安装为其他 Minecraft 版本或加载器构建的 JAR。加载器的精确固定版本记录在 `gradle/targets.json` 中；模组元数据中的版本范围有意限制为所选 Minecraft 发行版，而非未经测试的一系列发行版。

| 目标 | 服务端 Java | 加载器 |
| --- | --- | --- |
| `forge-1.16.5` | 8 | Forge |
| `forge-1.18.2` | 17 | Forge |
| `forge-1.19.2` | 17 | Forge |
| `forge-1.20.1` | 17 | Forge |
| `neoforge-1.20.4` | 17 | NeoForge |
| `neoforge-1.21.1` | 21 | NeoForge |
| `neoforge-1.21.8` | 21 | NeoForge |
| `neoforge-1.21.11` | 21 | NeoForge |

这些是初始构建目标，并不表示兼容所有中间发行版。Minecraft 26.x 暂缓支持：它需要 Java 25 和独立的 Gradle 9 运行环境，而旧版 Forge 构建使用 Gradle 8。
实际执行过的验证见 `docs/validation.md`。

使用 JDK 21 运行 Gradle，并为所选工具链安装 JDK 8、17 和 21。Gradle 可以发现本地安装；对于非标准路径，请在用户级 `~/.gradle/gradle.properties` 中设置 `org.gradle.java.installations.paths`。

```sh
# 默认目标：Forge 1.20.1
bash gradlew build

# 选择其他目标
bash gradlew -Ptarget=neoforge-1.21.1 build
bash gradlew -Ptarget=forge-1.16.5 build

# 无需下载 Minecraft / 加载器工具链即可测试监控功能
bash gradlew -Ptarget=core build
bash gradlew -Ptarget=core -PcoreTestJavaVersion=8 :core:test
```

将 `build/<target>/libs/` 中的 JAR 安装到服务端的 `mods/` 目录。
`devlibs/` 中的 JAR 和 `core/build/libs/` 中的 JAR 都不是可独立使用的模组。构建会验证可安装 JAR 包含经过包名重定位的监控依赖以及正确的加载器元数据。Forge 产物在依赖打包后执行重混淆。

CI 读取同一目标矩阵，并独立构建每个目标。新增版本需要固定加载器版本、兼容的适配器以及成功的构建；只有同时验证服务端启动和指标抓取后，才能宣称该版本经过运行时测试。

## 配置

模组 ID 仍为 `forgeexporter`，通用配置文件仍为 `config/forgeexporter-common.toml`。现有前缀、标签和指标配置键保持不变。
配置重载会在服务端线程上重启 exporter，关闭旧监听器和注册表，同时重置滚动 tick 数据及离线玩家数据。

```toml
prefix = "mc."

[tags]
server = "survival"

[prometheus]
enabled = true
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

Java 17/21 目标保留 Jetty TCP、gzip 和 Unix 域套接字支持。在 Java 8（Forge 1.16.5）上，请将 `unixSocketPath` 留空并使用 TCP；在该版本上配置 Unix 套接字会产生明确的启动错误。在 Windows 上，现代传输实现会回退到 TCP，因为该传输实现不支持 Windows 上的 Unix 套接字。

Java 8 TCP 传输实现为 JDK 的 `sun.net.httpserver.maxReqTime` 和 `sun.net.httpserver.maxRspTime` 提供十秒默认值，不覆盖运维人员的设置。这些属性属于特定实现，作用于整个 JVM，并在 JDK HTTP 服务器初始化时只读取一次。它们可能影响使用该服务器的其他模组；如果其他模组已先行初始化该服务器，exporter 再设置这些属性就太晚了。若要确保初始化时属性已存在，请添加：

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
node tools/smoke-server.mjs --all --eula-file run/eula.txt --skip-install --force-gc
```

EULA 文件必须已包含你的明确接受声明；测试工具不会自行接受条款。首次运行时请省略 `--skip-install`。测试工具使用 `JAVA_HOME_8_X64`、`JAVA_HOME_17_X64`、`JAVA_HOME_21_X64`（或 `JAVA8_HOME`、`JAVA17_HOME`、`JAVA21_HOME`），并回退到 `/usr/lib/jvm/java-<version>-openjdk`。

`build/smoke/` 是保留的临时工作区。测试工具会覆盖测试服务器的模组和配置，使用回环监听器及有时间限制的子进程，并记录产物哈希、日志及抓取结果。切勿将生产世界或配置放在这里。临时服务器使用 `sync-chunk-writes=false`；这些测试不验证生产环境同步写入的持久性或停机耗时。

## 目录结构

- `core/`：兼容 Java 8 的指标、快照、生命周期和 TCP 传输实现；不导入 Minecraft 或加载器类。
- `adapter-tests/`：使用游戏及传输测试替身，对共享服务端适配器进行生命周期测试；真实加载器的链接兼容性由平台构建和冒烟测试检查。
- `transport-jetty/`：Java 17+ 传输实现，包含 Unix 套接字支持。
- `adapters/common/`：所有目标共用的服务端线程采样逻辑。
- `adapters/versioned/`：各发行版之间的 Minecraft 公共 API 差异。
- `adapters/templates/`：带类型的加载器事件/配置适配器，在构建时展开。
- `adapters/resources/`：加载器专用的元数据模板。
- `platform/`：单个选定的 Minecraft 构建，输出按目标隔离。
- `gradle/targets.json`：构建和 CI 矩阵。

兼容性研究和一手来源引用见 `docs/multiversion-research.md`。
