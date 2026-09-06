# Forge Exporter 版本扩展核验

研究日期：**2026-09-05 UTC**。本轮目标是在现有八目标之外尽量覆盖正式 Minecraft 版本，保持 **MC 1.16.5 下界、Forge 截止 1.20.1、NeoForge 从 1.20.2 开始**，并纳入 26.x。本文是给父会话的实施输入，**不是构建成功或运行兼容性声明**。

本轮仅新增本文件；没有修改 `targets.json`、源码、构建配置或原有文档，也没有执行 Gradle、编译、安装器或游戏启动。下载与归档解析缓存位于 `/tmp/version-expansion-evidence/`。现有 `multiversion-research.md`、`validation.md`、`runtime-smoke.md` 保持历史含义；本文不追改它们。研究期间工作树存在其他会话的并行实施，本文对模板的提醒依据研究开始时读取的八目标配置，不保证对应后续工作树。

## 1. 结论与选择规则

**最大候选矩阵为 33 个目标：12 Forge + 21 NeoForge，比现有八目标增加 25 个。**其中 25 个目标有无预发行后缀的加载器，另 8 个正式 MC 目标只有 beta 加载器。建议都列入实施计划，但后者必须明确标为实验性候选，不得省去版本中的 `-beta`。

本轮将以下概念分开：

- **正式 MC**：Mojang `version_manifest_v2.json` 中 `type == "release"` 的条目，不是根据版本字符串没有 `snapshot` 来猜测。
- **稳定加载器 pin**：在该 MC 目标对应的发布记录中，选择无 alpha/beta/RC 等后缀的最新数值版本；它不等同于 Forge `recommended`，也不代表 exporter 已验证。
- **仅预发行加载器目标**：正式 MC 没有上述稳定加载器时，给出实际存在的最新 beta pin，并保持实验性标记。
- **产物绑定核验**：全部 33 个 pin 均实际下载了发布方 `userdev`、`sources`，并读取 `config.json` 中的 MCP/NeoForm 坐标；还下载了全部 33 份相应 MCP/NeoForm ZIP，核对其中的 `version`。12 个 Forge MDK ZIP 也全部取得。

Mojang 清单当前为正式版 **26.2**、快照 **26.3-pre-2**。26.x 的正式条目仅有 **26.1、26.1.1、26.1.2、26.2**；没有正式的 26.2.1 或 26.3，不能预生成这些发布目标。MC **1.17** 是正式版，但 Forge Maven 没有 `1.17-*` 坐标，Forge promotions 也没有对应发布条目；1.17.1 是本范围的第一个 1.17 系列 Forge 目标。[M1][F1][F2][N1]

**不能使用 Maven 顶层 `release` 选 MC 目标。**本次 Forge 顶层 `release` 是 `1.19.4-45.4.5`，NeoForge 顶层 `release` 是 `26.1.2.103`，两者都不能代表最新支持的游戏版本。Forge `lastUpdated=20260827045925`，NeoForge `lastUpdated=20260904081257`。本轮按目标分组、数值比较，再通过实际归档中的游戏绑定确认。[F1][N1]

## 2. Forge 完整矩阵

下表 pin 均在官方 Maven `<versions>` 中，均与 promotions 的该 MC `latest` 一致，且对应 userdev、sources、MDK 可下载。坐标中的游戏版本不能省略。`recommended` 一列仅用于避免把“最新”误写成“推荐”；空缺表示本次 promotions 没有该键，而不是断言加载器不可用。[F1][F2][F3]

| MC 正式版 | 最新无后缀加载器完整坐标 | 官方 recommended | 游戏/适配器 Java | 数据包/资源包格式 | 主要适配边界 |
| --- | --- | --- | --- | --- | --- |
| 1.16.5 | `net.minecraftforge:forge:1.16.5-36.2.42` | 36.2.34 | 8 | 6 / 6 | MCP 类名、旧生命周期、`File` 路径 |
| 1.17.1 | `net.minecraftforge:forge:1.17.1-37.1.1` | 37.1.1 | **16** | 7 / 7 | Mojmap 类名，但独有 `fmlserverevents` 包及 `File` 路径 |
| 1.18 | `net.minecraftforge:forge:1.18-38.0.17` | 无 | 17 | 8 / 8 | 新生命周期；玩家 `getPlayer()` |
| 1.18.1 | `net.minecraftforge:forge:1.18.1-39.1.2` | 39.1.0 | 17 | 8 / 8 | 同上 |
| 1.18.2 | `net.minecraftforge:forge:1.18.2-40.3.12` | 40.3.0 | 17 | 9 / 8 | 同上；资源/数据格式分离 |
| 1.19 | `net.minecraftforge:forge:1.19-41.1.0` | 41.1.0 | 17 | 10 / 9 | 玩家改 `getEntity()`；tick 可取 server |
| 1.19.1 | `net.minecraftforge:forge:1.19.1-42.0.9` | 无 | 17 | 10 / 9 | 同上 |
| 1.19.2 | `net.minecraftforge:forge:1.19.2-43.5.2` | 43.5.0 | 17 | 10 / 9 | 已有目标，保留其最新 pin |
| 1.19.3 | `net.minecraftforge:forge:1.19.3-44.1.23` | 44.1.0 | 17 | **10 / 12** | 不要误把数据格式也写成 12 |
| 1.19.4 | `net.minecraftforge:forge:1.19.4-45.4.5` | 45.4.0 | 17 | **12 / 13** | Forge typed-pack 键名改变 |
| 1.20 | `net.minecraftforge:forge:1.20-46.0.14` | 无 | 17 | 15 / 15 | 独立于 1.20.1 的发布目标 |
| 1.20.1 | `net.minecraftforge:forge:1.20.1-47.4.23` | 47.4.10 | 17 | 15 / 15 | Forge 上界 |

Java 来自逐版本 Mojang JSON，1.17.1 还与 MDK 及 MCP `java_target` 交叉核验。pack 格式来自对应 MDK；容易混淆的 1.17.1、1.19.3、1.19.4 另读取了 Mojang 服务端 JAR 的 `version.json`，结果与表一致，**并没有发现 1.19.3 的 MDK 数据格式 10 是错误值**。[M2][M3][F3]

Forge userdev 的确切 MCP 版本如下，组和 artifact 均为 `de.oceanlabs.mcp:mcp_config`，扩展名 `@zip`：

| MC | MCP 固定版本 |
| --- | --- |
| 1.16.5 | `1.16.5-20210115.111550` |
| 1.17.1 | `1.17.1-20210706.113038` |
| 1.18 | `1.18-20211130.085255` |
| 1.18.1 | `1.18.1-20211210.034407` |
| 1.18.2 | `1.18.2-20220404.173914` |
| 1.19 | `1.19-20220607.102129` |
| 1.19.1 | `1.19.1-20220727.212338` |
| 1.19.2 | `1.19.2-20220805.130853` |
| 1.19.3 | `1.19.3-20221207.122022` |
| 1.19.4 | `1.19.4-20230314.122934` |
| 1.20 | `1.20-20230608.053357` |
| 1.20.1 | `1.20.1-20230612.114412` |

这些是所选 Forge 的内部开发数据绑定，不建议在目标配置里另行覆盖成其他 MCP 版本。[F3][F4]

## 3. NeoForge 完整矩阵

下表所有加载器坐标均为 **`net.neoforged:neoforge:<pin>`**，包括 1.20.2。不要用早期 MC 1.20.1 的 `net.neoforged:forge` 坐标替代。NeoForm 坐标均为 `net.neoforged:neoform:<版本>@zip`。FML 列来自 userdev 中的 **`net.neoforged.fancymodloader:loader`** 依赖，不是从 NeoForge 大版本计算。[N1][N2][N3]

| MC 正式版 | NeoForge pin | 加载器渠道 | Java | userdev 绑定的 NeoForm | FML loader |
| --- | --- | --- | --- | --- | --- |
| 1.20.2 | `20.2.93` | 稳定 | 17 | `1.20.2-20231019.002635` | 1.0.16 |
| 1.20.3 | `20.3.8-beta` | **仅 beta** | 17 | `1.20.3-20231205.165107` | 1.0.16 |
| 1.20.4 | `20.4.251` | 稳定 | 17 | `1.20.4-20240627.114801` | 2.0.17 |
| 1.20.5 | `20.5.21-beta` | **仅 beta** | 21 | `1.20.5-20240423.152201` | 3.0.18 |
| 1.20.6 | `20.6.141` | 稳定 | 21 | `1.20.6-20240627.102356` | 3.0.45 |
| 1.21 | `21.0.167` | 稳定 | 21 | `1.21-20240613.152323` | 4.0.23 |
| 1.21.1 | `21.1.249` | 稳定 | 21 | `1.21.1-20240808.144430` | 4.0.44 |
| 1.21.2 | `21.2.1-beta` | **仅 beta** | 21 | `1.21.2-20241022.151510` | 4.0.29 |
| 1.21.3 | `21.3.97` | 稳定 | 21 | `1.21.3-20241023.131943` | 5.0.8 |
| 1.21.4 | `21.4.157` | 稳定 | 21 | `1.21.4-20241203.161809` | 6.0.18 |
| 1.21.5 | `21.5.98` | 稳定 | 21 | `1.21.5-20250325.162830` | 7.0.13 |
| 1.21.6 | `21.6.20-beta` | **仅 beta** | 21 | `1.21.6-20250617.151856` | 9.0.2 |
| 1.21.7 | `21.7.25-beta` | **仅 beta** | 21 | `1.21.7-20250711.194848` | 9.0.14 |
| 1.21.8 | `21.8.54` | 稳定 | 21 | `1.21.8-20250717.133445` | 9.0.18 |
| 1.21.9 | `21.9.16-beta` | **仅 beta** | 21 | `1.21.9-20250930.151910` | 10.0.14 |
| 1.21.10 | `21.10.64` | 稳定 | 21 | `1.21.10-20251010.172816` | 10.0.32 |
| 1.21.11 | `21.11.45` | 稳定 | 21 | `1.21.11-20251209.172050` | 10.0.36 |
| 26.1 | `26.1.0.19-beta` | **仅 beta** | 25 | `26.1-1` | 11.0.5 |
| 26.1.1 | `26.1.1.15-beta` | **仅 beta** | 25 | `26.1.1-1` | 11.0.5 |
| 26.1.2 | `26.1.2.103` | 稳定 | 25 | `26.1.2-1` | 11.0.15 |
| 26.2 | `26.2.0.76` | 稳定 | 25 | `26.2-2` | 11.0.16 |

具体实验性坐标为：

```text
net.neoforged:neoforge:20.3.8-beta
net.neoforged:neoforge:20.5.21-beta
net.neoforged:neoforge:21.2.1-beta
net.neoforged:neoforge:21.6.20-beta
net.neoforged:neoforge:21.7.25-beta
net.neoforged:neoforge:21.9.16-beta
net.neoforged:neoforge:26.1.0.19-beta
net.neoforged:neoforge:26.1.1.15-beta
```

**没有“只能选 alpha”的正式 MC 目标。**元数据里确有 `26.1.0.0-alpha.15+pre-3`、`26.1.0.0-alpha.14+snapshot-11` 等 alpha 条目，但它们的版本命名指向预发布/快照，而且正式 26.1 已有上表的 beta。不要仅凭 `26.1.0.` 前缀把 alpha 快照归入正式 26.1 的稳定候选。[N1]

游戏 ID **`1.21` 不写作 `1.21.0`**；游戏 ID **`26.1`、`26.2` 不写作 `26.1.0`、`26.2.0`**。后者额外的零属于加载器命名约定，不属于精确 Minecraft 依赖范围。26.1.2 不能替代 26.1/26.1.1 作为“兼容同一大版”的证据。[M1][N2]

## 4. Forge 1.17.1 与中间版本的源码适配

### 4.1 Java 16 是真实目标，不是推测

1.17.1 的四份相互独立的发布方数据一致：

1. Mojang 版本 JSON：`javaVersion.majorVersion = 16`。
2. Mojang 服务端 JAR 的 `version.json`：`java_version = 16`。
3. `forge-1.17.1-37.1.1-mdk.zip/build.gradle`：`JavaLanguageVersion.of(16)`，原始 MDK 使用 ForgeGradle `5.1.+`。
4. MCP `1.17.1-20210706.113038/config.json`：`java_target = 16`、`official = true`。[M2][M3][F3][F4]

因此不能把“当前构建插件需要在 Java 17/21 上运行”转写为“Minecraft/Forge 1.17.1 要求 Java 17”。**Gradle 守护进程、适配器编译字节码、游戏运行 JDK 是三个不同设置。**若要保留上游 Java 16 基线，候选目标应为 `java=16`、类文件 major 60；Jetty 12 所需的 Java 17 不能被重定位或 `--release 16` 降级。本项目开始时的传输选择 `java >= 17 ? jetty : jdk` 可以让该目标走 Java 8 兼容的 TCP 传输，但 Unix 套接字支持仍需单独实现/验证。

可以另做“只支持在 Java 17 上运行 1.17.1”的产品决策，但那是 exporter 新增的运行环境限制，**不是本研究证实的 Forge 最低要求**。本轮未在 Java 16 或 17 上启动该 Forge，也未审计全部传递依赖的字节码，不能声明两者都已成功运行。

### 4.2 必须拆开的三个边界

| 关注项 | 1.16.5 | 1.17.1 | 1.18 / 1.18.1 / 1.18.2 | 1.19 至 1.20.1 |
| --- | --- | --- | --- | --- |
| 世界类 | `net.minecraft.world.server.ServerWorld` | `net.minecraft.server.level.ServerLevel` | 同 1.17.1 | 同 1.17.1 |
| 玩家类 | `net.minecraft.entity.player.ServerPlayerEntity` | `net.minecraft.server.level.ServerPlayer` | 同 1.17.1 | 同 1.17.1 |
| 实体类 | `net.minecraft.entity.Entity` | `net.minecraft.world.entity.Entity` | 同 1.17.1 | 同 1.17.1 |
| 维度键类 | `net.minecraft.util.RegistryKey` | `net.minecraft.resources.ResourceKey` | 同 1.17.1 | 同 1.17.1 |
| 生命周期包 | `net.minecraftforge.fml.event.server` | **`net.minecraftforge.fmlserverevents`** | `net.minecraftforge.event.server` | 同 1.18 |
| 生命周期类 | `FMLServerStartedEvent` / `FMLServerStoppingEvent` / `FMLServerStoppedEvent` | 同名，但包不同 | `ServerStartedEvent` / `ServerStoppingEvent` / `ServerStoppedEvent` | 同 1.18 |
| 玩家事件访问器 | `getPlayer()` | `getPlayer()` | `getPlayer()` | **`getEntity()`** |
| `TickEvent.ServerTickEvent.getServer()` | 无 | 无 | 无 | 有 |
| `LevelStorageAccess.getDimensionPath(...)` 返回 | `File` | **`File`** | **`Path`** | `Path` |
| tick 耗时数组 | `tickTimes` | `tickTimes` | `tickTimes` | `tickTimes` |

生命周期、玩家和 tick 行逐项检查了全部 12 个 Forge sources JAR。1.17.1 官方 MDK 也导入 `net.minecraftforge.fmlserverevents.FMLServerStartingEvent`；这不是 `net.minecraftforge.fml.event.server` 的别名。[F3][F5]

Minecraft 路径签名来自对应 Mojang mappings：**返回类型从 File 改为 Path 的正式版边界是 1.18，不是 1.17**。1.17.1 不能直接使用现有 modern `Path` 返回模板，也不能使用 1.16.5 的 MCP 类导入模板。`MinecraftServer.getWorldPath(LevelResource)` 则在这些版本中已经返回 `Path`，不要将它和 `LevelStorageAccess.getDimensionPath(ResourceKey)` 混为同一个方法。[M4]

**MCP 与 Mojmap 的区别**：Forge 1.16.5 的官方映射构建仍使用 MCP 类名，方法/字段可采用官方名；从 1.17 开始切到官方类名/包。直接照 Mojang 1.16.5 的 mappings 导入 `ServerLevel` 会错。1.17.1 的 MCP 配置已有 `official=true`，其 sources/MDK 中的现代导入也可验证此边界。[F4][F5][F6]

### 4.3 构造器、事件与当前模板风险

1.17.1 的 `net.minecraftforge:javafmllanguage:1.17.1-37.1.1:sources` 内 `FMLModContainer` 明确调用 `modClass.getDeclaredConstructor().newInstance()`。应提供 **public 无参入口构造器**，用 `FMLJavaModLoadingContext.get().getModEventBus()` 接入模组总线，配置注册走 `ModLoadingContext.get().registerConfig(...)` 与 `net.minecraftforge.common.ForgeConfigSpec`。[F5]

对开始时读取的模板配置，有以下实施提醒：

- 不要让 `legacyLifecycle` 同时决定 Minecraft 世界/玩家类是否使用 MCP 名称。1.17.1 是“旧式事件名称、独立事件包、现代游戏类名”的组合。
- 玩家访问器条件要覆盖 **1.16.5、1.17.1、1.18、1.18.1、1.18.2**，不能只列原有的 1.16.5 和 1.18.2。
- 1.16.5 至 1.18.2 的 tick 事件没有 `getServer()`；可从启动生命周期保留当前 server，停止时清除。不要从不存在的方法取服务器。
- 所有这些 Forge 目标继续用 `net.minecraftforge.event.TickEvent.ServerTickEvent`，按 `Phase.START` 过滤以维持每 tick 一次统计。不要套用 NeoForge 的 `Pre` 类。
- `ServerStoppingEvent` 是开始停止，`Stopped` 才是完成停止。配置重载可能来自非服务器线程，仍需遵守现有快照/调度边界。

这里建议将入口、生命周期包、Minecraft 类名族、玩家访问器及路径返回类型分别描述；不要求父会话照搬某种新的抽象，也没有为这些候选创建新源码。

## 5. NeoForge 1.20.2 至 1.20.6 的精确边界

### 5.1 FML 1：支持注入，但不能使用新配置注册 API

`20.2.93` 和 `20.3.8-beta` **都绑定 FML 1.0.16**。已读取实际发布的 `language-java`、`core`、`loader`、`events` 源码，不以当前 FML 主分支代替。[N2][N4]

FML 1.0.16 的 `FMLModContainer`：

- 要求入口类恰有 **一个 public 构造器**。
- 允许注入 `IEventBus`、`ModContainer`、`FMLModContainer`、`Dist`，参数类型不可重复；不在允许列表中的类型会报错。
- 因而 `public ForgeExporter(IEventBus modBus)` 可用，`IEventBus, ModContainer` 也在注入能力范围内。不能照 Forge 新模板注入 `FMLJavaModLoadingContext`。
- **`ModContainer` 没有 `registerConfig`**。应调用 `net.neoforged.fml.ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, spec)`，不是 `container.registerConfig(...)`。

配置规范的确切类名为 **`net.neoforged.neoforge.common.ModConfigSpec`**，在选定的 `20.2.93` sources 中已存在；不存在同包的 `ForgeConfigSpec.java`。因此相对 Forge 必须改名为 `ModConfigSpec`，但**不能声称“1.20.2 最新稳定 pin 仍叫 ForgeConfigSpec，1.20.4 才改名”**。接口是当时的 `net.neoforged.fml.config.IConfigSpec<T>`；到所选 1.21 系列的 FML 4，接口改为非泛型 `IConfigSpec`，不应把新接口实现回移到 FML 1。[N2][N4]

官方 `neoforged/MDK` 的 **`1.20.2` 分支**也使用 `ExampleMod(IEventBus)` 和 `ModLoadingContext.get().registerConfig(...)`。尝试的 `archive/1.20.2`、`archive/1.20.3` 路径返回 404，不能把缺失路径当成“没有该游戏目标”的证据；1.20.3 的结论由固定 userdev/FML 源码给出。[N5]

FML 2.0.17（所选 1.20.4）仍通过 `ModLoadingContext` 注册配置；FML 3.0.18（所选 1.20.5）已提供 `ModContainer.registerConfig`，旧 `ModLoadingContext` 方法仅作弃用转发。1.20.5 MDK 的入口为 `IEventBus, ModContainer`。因此新配置注册方式的目标矩阵边界是 **1.20.5**，不是 1.21。[N4][N5]

### 5.2 20.3 与 20.5 是两个不同的 tick 变化

| 目标 | NeoForge tick 事件 | 阶段过滤 | 读取 server | 原版 tick 耗时读取 |
| --- | --- | --- | --- | --- |
| 20.2.93 / MC 1.20.2 | `net.neoforged.neoforge.event.TickEvent.ServerTickEvent` | `phase == TickEvent.Phase.START` | `event.getServer()` | `server.tickTimes` |
| 20.3.8-beta / MC 1.20.3 | **仍为上述事件** | **仍按 phase** | 同上 | **`server.getTickTimesNanos()`** |
| 20.4.251 / MC 1.20.4 | 同 20.3 | 同上 | 同上 | 同上 |
| 20.5.21-beta / MC 1.20.5 起 | **`net.neoforged.neoforge.event.tick.ServerTickEvent.Pre` / `.Post`** | 订阅 `Pre`；无旧 phase 字段 | `event.getServer()` | 同上 |

前四个 pin 的 sources 已直接检查，且 userdev 的 `MinecraftServer.java.patch` 确认 20.2/20.3/20.4 都经 `EventHooks.onPreServerTick/onPostServerTick` 触发。**不要因 hook 名称出现 Pre/Post 就推断事件已经拆成 Pre/Post 类。**实际事件类型以 `TickEvent.java` 或 `event/tick/ServerTickEvent.java` 为准。[N2]

1.20.2 与 1.20.3 的 Minecraft mappings 分别给出 `long[] tickTimes` 与 `long[] tickTimesNanos` 加 `getTickTimesNanos()`，这是游戏 API 的边界。方法名中的 Nanos 必须保留单位含义。`haveTime()` / `hasTime()` 是时间预算布尔检查，不是 tick 耗时样本。[M4][N2]

整个 NeoForge 矩阵中，玩家登录/退出事件仍在 `net.neoforged.neoforge.event.entity.player.PlayerEvent`，玩家通过 `getEntity()` 取得。服务器 Started/Stopping/Stopped 仍在 `net.neoforged.neoforge.event.server`。生命周期、玩家、tick 订阅游戏总线 `NeoForge.EVENT_BUS`；`net.neoforged.fml.event.config.ModConfigEvent` 实现 `IModBusEvent`，接模组总线。FML 1 的重载事件源码已经明确“可能不在服务端或客户端线程”，这不是新版才有的限制。[N2][N4]

## 6. 元数据 schema 边界

### 6.1 模组 TOML

以下规则针对上表的确切 pin。不能据此宣称同一 MC 线上的每个早期 alpha/beta 都具有相同 schema。[N4][N5]

| 所选目标 | 文件名（均位于 META-INF） | 语言加载器声明 | 依赖 schema | 实施模板分类建议 |
| --- | --- | --- | --- | --- |
| 全部 Forge 1.16.5 至 1.20.1 | `mods.toml` | `modLoader="javafml"`；`loaderVersion` 下界分别 36/37/38/39/40/41/42/43/44/45/46/47 | `mandatory=true`，加载器依赖 `modId="forge"` | `forge` |
| Neo 20.2.93、20.3.8-beta / FML 1 | **`mods.toml`** | 必须声明；`javafml`、`[1,)` | **`mandatory=true`**，`modId="neoforge"` | `neo-fml1` |
| Neo 20.4.251 / FML 2 | **`mods.toml`** | 必须声明；归档 MDK 用 `javafml`、`[2,)` | **`type="required"`** | `neo-fml2` |
| Neo 20.5/20.6、1.21 至 1.21.4 / FML 3 至 6 | **`neoforge.mods.toml`** | 必须声明；当前对应 MDK 常用 `javafml`、`[1,)` | `type="required"` | `neo-explicit-loader` |
| Neo 1.21.5 至 1.21.11、全部 26.x / 所选 FML 7、9、10、11 | `neoforge.mods.toml` | **可省略两项，当前 MDK 也省略** | `type="required"` | `neo-implicit-loader` |

解析器证据：

1. **FML 1.0.16 `ModInfo.ModVersion`**：读取 `mandatory`，缺失会抛 `Missing required field mandatory in dependency`。只填 `type="required"` 不兼容 1.20.2/1.20.3。
2. **FML 2.0.17 和 3.0.18 `ModInfo.ModVersion`**：先读 `type`，对 `mandatory` 有弃用回退；在开发环境可能因使用弃用键而报错。新模板应直接填 `type`。
3. **FML 4.0.44**：已经去除上述 `mandatory` 回退，`type` 未填时按其默认必需依赖处理；不要靠旧 `mandatory=false` 表达可选依赖。
4. **FML 1/2 `ModFileParser`**：查找 `META-INF/mods.toml`；**FML 3 `AbstractModProvider.MODS_TOML`** 已改为 `META-INF/neoforge.mods.toml`。文件名变化在 1.20.5。
5. **FML 6.0.18 `ModFileInfo`**：缺 `modLoader`/`loaderVersion` 会报错；**FML 7.0.13** 开始允许读取为 null，`LanguageProviderLoader` 将未声明的加载器默认到 Java FML。仅填 `loaderVersion` 而不填 `modLoader` 仍会报错。因此在完整扩展矩阵中，**省略声明的边界应放到 1.21.5，而不是原八目标中的 1.21.8**。

`loaderVersion` 是语言加载器约束，NeoForge Maven pin 是另一个版本体系；不能将 `21`、`26` 或 FML 依赖的大版本机械写进去。使用上述模板/解析器允许的范围，并以 NeoForge 依赖约束固定目标。对于初次验证，建议 Minecraft 与加载器依赖都采用精确范围，例如 `[1.20.3]` 与 `[20.3.8-beta]`，后续扩大范围必须另有测试证据。

每个依赖表都应使用 **`[[dependencies.forgeexporter]]`**，与实际 `modId` 一致。`side="SERVER"` 仅控制依赖适用侧，不是“让模组只在服务器加载”的开关。本文不以元数据静态检查替代原版客户端加入、集成服务器或配置重载测试。

### 6.2 Forge pack.mcmeta

- 1.16.5、1.17.1、1.18、1.18.1 官方 MDK 仅需要单一 `pack_format`，分别 6、7、8、8。
- 所选 1.18.2 至 1.19.3 的 `ForgeHooks.readTypedPackFormats` 根据 `PackType` 关联的版本类型生成 **`forge:resource_pack_format` / `forge:data_pack_format`**。
- 从所选 **1.19.4** 开始，`ForgeHooks.makePackFormatKey` 改用 `PackType.name()`，因此键变成 **`forge:client_resources_pack_format` / `forge:server_data_pack_format`**。1.19.4 MDK 确实使用 `forge:server_data_pack_format: 12` 和 `pack_format: 13`。
- 1.20/1.20.1 的两种格式都为 15，MDK 仅写 `pack_format: 15`。复制旧的 typed 键未必报错，但不能假定加载器仍然读取它们。

父会话如保留统一 `dataPackFormat/resourcePackFormat` 字段，资源模板和归档检查器也要选择正确键名，而不只是替换数值。以上来自确切 Forge sources 与 MDK，不靠社区版本表。[F3]

26.2 服务端 `version.json` 已使用 `resource_major=88/resource_minor=0`、`data_major=107/data_minor=1`；其内置数据包 `pack.mcmeta` 使用 `min_format: [107, 1]` 与 `max_format: 107`。这不能套用旧 Forge 的两个整数加 typed 键模板。**本文未将这些 pack 字段写入 NeoForge 候选 JSON**；exporter 是否需要自带资源/数据包，及新版完整范围 schema 的首次引入版本，仍应由实现会话按实际需求核验。[M3]

### 6.3 userdev 与 MCP/NeoForm 不是同一个 schema

本轮所有 33 个 userdev 的顶层 `config.json.spec` 都为 **2**。但它们引用的数据归档并不都是同一格式；不能只检查 userdev 的 `spec` 决定使用旧映射流程。[F4][N3]

| 所选目标 | MCP/NeoForm config.spec | 相关字段 |
| --- | --- | --- |
| Forge 1.16.5 | 1 | 未声明 `official`、`java_target`；不能把缺字段解释成 Java 17 |
| Forge 1.17.1 | 2 | `official=true`、`java_target=16` |
| Forge 1.18 至 1.19.3 | 3 | `official=true`、`java_target=17` |
| Forge 1.19.4 至 1.20.1 | 4 | `official=true`、`java_target=17` |
| 全部 Neo 1.20.2 至 1.21.11 | 4 | `official=true`；Java 17/21 按游戏边界变化 |
| 全部四个正式 26.x 目标 | **6** | `java_target=25`；`data` 不再含旧 `mappings`；函数使用 `classpath` 等新版结构 |

本范围的选定归档中没有 spec 5，不能因此声称上游从未有过 spec 5。26.1 NeoForm 的 `preProcessJar` 已调用 `PROCESS_MINECRAFT_JAR --no-mod-manifest`；26.2 还增加 `--no-dist-annotations`。本研究只检查配置，**未执行这些处理器或反编译任务**。

## 7. 26.x 构建运行器、插件与 Game API

### 7.1 两套 Gradle 运行器

| 范围 | 建议守护进程 | 建议 Gradle | 编译/游戏工具链 | 理由 |
| --- | --- | --- | --- | --- |
| Forge 及 Neo 1.20.2 至 1.21.11 | Java 21 | 保留项目 Gradle 8.14.5 路线 | 8 / 16 / 17 / 21 | ForgeGradle 6.0.54 源码检查 `>=8.1` 且 `<9.0` |
| Neo 全部正式 26.x | Java 25 | **9.2.1**，与当前官方 MDK 一致 | **25** | Gradle 从 **9.1.0** 才正式支持 Java 25 工具链和运行自身 |

Gradle 8 守护进程运行于 Java 21，再指定 Java 25 工具链，并不能消除 Gradle 官方工具链支持边界。反过来，把所有目标的 wrapper 直接升级 Gradle 9，也会触发 FG6 的版本检查。父会话可在外层按目标编排两个 runner；不要关闭 FG 的环境检查来宣称已经兼容。[G1][G2][G3]

1.17.1 使用现代 FG6 的解析/重映射是否全程成功，本轮没有构建验证；原始 37.1.1 MDK 用 FG5.1，因此需要保留这一明确测试门槛。

### 7.2 ModDevGradle 支持证据

**建议 26.x 固定 `net.neoforged.moddev` 2.0.146。**插件标记为 `net.neoforged.moddev:net.neoforged.moddev.gradle.plugin:2.0.146`，实现 artifact 为 `net.neoforged:moddev-gradle:2.0.146`。本轮已获取插件元数据、实现源码、模块元数据与已发布 changelog。[G4]

| MDG 版本 | 一手证据及含义 |
| --- | --- |
| 2.0.68-beta | changelog 记录修复 1.20.4 兼容性；不能只看旧 README 的“21.0 起”注释 |
| 2.0.94 | changelog 记录修复 Gradle 9 兼容性；这不是 26.x 游戏支持证明 |
| **2.0.131** | changelog 明确 `Support for 26.1 / unobfuscated Minecraft`，是这一能力的已记录起点 |
| 2.0.140 | 修复/扩展本地 NeoForge alpha 版本解析，区分未知与不可解析的 NeoForm 版本 |
| **2.0.144** | 更新生成的 MC 版本列表到 **26.2**；比“能解析类似字符串”更直接 |
| **2.0.146** | 当前元数据最新版本；更新 NeoForm Runtime 到 **2.0.27**；26.1 与 26.2 当前官方 MDK 均选此版本 |

不能将 2.0.131 表述为“已证明支持所有后续 26.x”，也不能根据这里的静态证据断言某个最早版本一定能完成本项目 26.2 构建。**2.0.146 是本轮证据最完整的共同候选 pin**，最终由构建会话验证。

已发布的 `VersionCapabilitiesInternal` 明确处理：

- 1.20.5 的 mod locator 变化；1.21.9 的 legacy classpath 移除。
- `26.2.0.76` 这类四段 NeoForge 版本，转换成真实游戏 ID `26.2`。
- 新 NeoForm `26.2-2` 与旧 `1.21.11-20251209.172050` 两种命名。
- 1.21.11 之后 Java 25，以及 NeoForge 是否需合并到 Minecraft JAR 的变化。

对 1.20.2/1.20.3 的 FML 1，MDG 有旧版本 capability 代码不等于完整运行支持已经证实。建议父会话优先沿用项目现有 **NeoGradle 7.0.192** 路线作旧 Neo 候选，再分别测试；或在独立任务中验证 MDG。本文没有用“插件能解析版本字符串”替代 FML 1 的开发启动证明。

### 7.3 Game API 包与事件：哪些变了，哪些没变

26.1、26.1.1、26.1.2、26.2 的四份 NeoForge sources 均已检查。**在本轮四个正式 26.x pin 中，没有证据支持把 exporter 所需 API 整体换成某个新的 `gameapi` 包。**实际仍为：[N2]

```text
net.neoforged.fml.common.Mod
net.neoforged.fml.ModContainer
net.neoforged.fml.config.ModConfig
net.neoforged.fml.event.config.ModConfigEvent
net.neoforged.neoforge.common.ModConfigSpec
net.neoforged.neoforge.common.NeoForge
net.neoforged.neoforge.event.server.ServerStartedEvent
net.neoforged.neoforge.event.server.ServerStoppingEvent
net.neoforged.neoforge.event.server.ServerStoppedEvent
net.neoforged.neoforge.event.tick.ServerTickEvent.Pre
net.neoforged.neoforge.event.tick.ServerTickEvent.Post
net.neoforged.neoforge.event.entity.player.PlayerEvent
net.neoforged.bus.api.IEventBus
net.neoforged.bus.api.SubscribeEvent
```

实际构造器仍可按 MDK 使用 `(IEventBus modEventBus, ModContainer modContainer)`，配置走 `modContainer.registerConfig(...)`。26.2 的 `NeoForge.EVENT_BUS` 明确拒绝 `IModBusEvent`，配置事件必须接模组总线。

**Minecraft Game API 的真实变化**：1.21.11 已经将 `ResourceLocation` 改成 `net.minecraft.resources.Identifier`，并将 `ResourceKey.location()` 改成 `identifier()`；这个边界在 **1.21.11**，不是 1.21.9，也不是 26.1。1.21.9 和 1.21.10 的实际 Mojang mappings 仍为 `ResourceLocation/location()`。[M4]

本轮读取 26.2 官方服务端 bundler 的 `META-INF/versions/26.2/server-26.2.jar`，对选定类静态运行 `javap -p`，确认：

| 26.2 类/成员 | 静态结果 |
| --- | --- |
| `net.minecraft.server.MinecraftServer` | 类文件 major **69**；`getTickTimesNanos()` 为 public，底层 `tickTimesNanos` 为 private |
| `MinecraftServer.storageSource` | 仍为 protected，不能因已去混淆就直接公共访问 |
| `MinecraftServer.getWorldPath(LevelResource)` | public，返回 `Path` |
| `net.minecraft.server.level.ServerLevel` | public `getPlayers(Predicate)`、`players()`、`getAllEntities()`、`getChunkSource()` |
| `net.minecraft.resources.ResourceKey` | `identifier()` 返回 `Identifier` |
| `LevelStorageSource.LevelStorageAccess.getDimensionPath(ResourceKey<Level>)` | public，返回 `Path` |

去混淆只改变名称/处理管线，不自动放宽访问权限、保证线程安全或保持二进制兼容。不要把 Forge SRG AT 条目直接用于 26.x，也不要对 NeoForge 发行 JAR 执行 Forge `reobfShadowJar`。[M3][G4]

**开发启动 schema**也要按版本读 userdev：20.2/20.3 使用 `BootstrapLauncher`、`forgeserveruserdev`、旧 classpath 与 FML 1 的 plugin/game layer libraries；1.21.9 之后 MDG 判定不再使用 legacy classpath，所选 21.10/21.11 的 userdev 声明 `noLegacyClasspath=true`。26.2 入口为 `net.neoforged.fml.startup.Server`，`args=[]`，JVM 参数包括 `--sun-misc-unsafe-memory-access=allow`、`--enable-native-access=ALL-UNNAMED`。不能从早期目标复制一套固定 launchTarget/JVM 模块参数。

## 8. 给父会话的结构化候选

以下 **JSON 是研究交换格式，不是当前 `targets.json` schema 的直接替代品**。`gameJava` 表示基线游戏/适配器目标；`metadataProfile` 取第 6 节的分类；`loaderChannel` 与 exporter 验证状态是两回事。所有行的 exporter 状态统一为 `research-only`。

这里刻意不指定现有 `sourceVariant`、`entrypointTemplate` 等值，以免父会话把尚未存在或不兼容的模板名当成现成实现。Forge 的 `loaderVersion` 不含 MC 前缀，与现有项目字段习惯一致；完整坐标生成规则为 `net.minecraftforge:forge:${minecraftVersion}-${loaderVersion}`。NeoForge 为 `net.neoforged:neoforge:${loaderVersion}`。

```json
{
  "researchedAt": "2026-09-05",
  "validation": "research-only",
  "minecraftFloor": "1.16.5",
  "targets": [
    {"id":"forge-1.16.5","family":"forge","minecraftVersion":"1.16.5","loaderVersion":"36.2.42","loaderChannel":"stable","gameJava":8,"metadataProfile":"forge","dataPackFormat":6,"resourcePackFormat":6},
    {"id":"forge-1.17.1","family":"forge","minecraftVersion":"1.17.1","loaderVersion":"37.1.1","loaderChannel":"stable","gameJava":16,"metadataProfile":"forge","dataPackFormat":7,"resourcePackFormat":7},
    {"id":"forge-1.18","family":"forge","minecraftVersion":"1.18","loaderVersion":"38.0.17","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":8,"resourcePackFormat":8},
    {"id":"forge-1.18.1","family":"forge","minecraftVersion":"1.18.1","loaderVersion":"39.1.2","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":8,"resourcePackFormat":8},
    {"id":"forge-1.18.2","family":"forge","minecraftVersion":"1.18.2","loaderVersion":"40.3.12","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":9,"resourcePackFormat":8},
    {"id":"forge-1.19","family":"forge","minecraftVersion":"1.19","loaderVersion":"41.1.0","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":10,"resourcePackFormat":9},
    {"id":"forge-1.19.1","family":"forge","minecraftVersion":"1.19.1","loaderVersion":"42.0.9","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":10,"resourcePackFormat":9},
    {"id":"forge-1.19.2","family":"forge","minecraftVersion":"1.19.2","loaderVersion":"43.5.2","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":10,"resourcePackFormat":9},
    {"id":"forge-1.19.3","family":"forge","minecraftVersion":"1.19.3","loaderVersion":"44.1.23","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":10,"resourcePackFormat":12},
    {"id":"forge-1.19.4","family":"forge","minecraftVersion":"1.19.4","loaderVersion":"45.4.5","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":12,"resourcePackFormat":13},
    {"id":"forge-1.20","family":"forge","minecraftVersion":"1.20","loaderVersion":"46.0.14","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":15,"resourcePackFormat":15},
    {"id":"forge-1.20.1","family":"forge","minecraftVersion":"1.20.1","loaderVersion":"47.4.23","loaderChannel":"stable","gameJava":17,"metadataProfile":"forge","dataPackFormat":15,"resourcePackFormat":15},
    {"id":"neoforge-1.20.2","family":"neoforge","minecraftVersion":"1.20.2","loaderVersion":"20.2.93","loaderChannel":"stable","gameJava":17,"fmlVersion":"1.0.16","metadataProfile":"neo-fml1"},
    {"id":"neoforge-1.20.3","family":"neoforge","minecraftVersion":"1.20.3","loaderVersion":"20.3.8-beta","loaderChannel":"beta","gameJava":17,"fmlVersion":"1.0.16","metadataProfile":"neo-fml1"},
    {"id":"neoforge-1.20.4","family":"neoforge","minecraftVersion":"1.20.4","loaderVersion":"20.4.251","loaderChannel":"stable","gameJava":17,"fmlVersion":"2.0.17","metadataProfile":"neo-fml2"},
    {"id":"neoforge-1.20.5","family":"neoforge","minecraftVersion":"1.20.5","loaderVersion":"20.5.21-beta","loaderChannel":"beta","gameJava":21,"fmlVersion":"3.0.18","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.20.6","family":"neoforge","minecraftVersion":"1.20.6","loaderVersion":"20.6.141","loaderChannel":"stable","gameJava":21,"fmlVersion":"3.0.45","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21","family":"neoforge","minecraftVersion":"1.21","loaderVersion":"21.0.167","loaderChannel":"stable","gameJava":21,"fmlVersion":"4.0.23","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21.1","family":"neoforge","minecraftVersion":"1.21.1","loaderVersion":"21.1.249","loaderChannel":"stable","gameJava":21,"fmlVersion":"4.0.44","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21.2","family":"neoforge","minecraftVersion":"1.21.2","loaderVersion":"21.2.1-beta","loaderChannel":"beta","gameJava":21,"fmlVersion":"4.0.29","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21.3","family":"neoforge","minecraftVersion":"1.21.3","loaderVersion":"21.3.97","loaderChannel":"stable","gameJava":21,"fmlVersion":"5.0.8","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21.4","family":"neoforge","minecraftVersion":"1.21.4","loaderVersion":"21.4.157","loaderChannel":"stable","gameJava":21,"fmlVersion":"6.0.18","metadataProfile":"neo-explicit-loader"},
    {"id":"neoforge-1.21.5","family":"neoforge","minecraftVersion":"1.21.5","loaderVersion":"21.5.98","loaderChannel":"stable","gameJava":21,"fmlVersion":"7.0.13","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.6","family":"neoforge","minecraftVersion":"1.21.6","loaderVersion":"21.6.20-beta","loaderChannel":"beta","gameJava":21,"fmlVersion":"9.0.2","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.7","family":"neoforge","minecraftVersion":"1.21.7","loaderVersion":"21.7.25-beta","loaderChannel":"beta","gameJava":21,"fmlVersion":"9.0.14","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.8","family":"neoforge","minecraftVersion":"1.21.8","loaderVersion":"21.8.54","loaderChannel":"stable","gameJava":21,"fmlVersion":"9.0.18","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.9","family":"neoforge","minecraftVersion":"1.21.9","loaderVersion":"21.9.16-beta","loaderChannel":"beta","gameJava":21,"fmlVersion":"10.0.14","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.10","family":"neoforge","minecraftVersion":"1.21.10","loaderVersion":"21.10.64","loaderChannel":"stable","gameJava":21,"fmlVersion":"10.0.32","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-1.21.11","family":"neoforge","minecraftVersion":"1.21.11","loaderVersion":"21.11.45","loaderChannel":"stable","gameJava":21,"fmlVersion":"10.0.36","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-26.1","family":"neoforge","minecraftVersion":"26.1","loaderVersion":"26.1.0.19-beta","loaderChannel":"beta","gameJava":25,"fmlVersion":"11.0.5","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-26.1.1","family":"neoforge","minecraftVersion":"26.1.1","loaderVersion":"26.1.1.15-beta","loaderChannel":"beta","gameJava":25,"fmlVersion":"11.0.5","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-26.1.2","family":"neoforge","minecraftVersion":"26.1.2","loaderVersion":"26.1.2.103","loaderChannel":"stable","gameJava":25,"fmlVersion":"11.0.15","metadataProfile":"neo-implicit-loader"},
    {"id":"neoforge-26.2","family":"neoforge","minecraftVersion":"26.2","loaderVersion":"26.2.0.76","loaderChannel":"stable","gameJava":25,"fmlVersion":"11.0.16","metadataProfile":"neo-implicit-loader"}
  ],
  "excluded": [
    {"minecraftVersion":"1.17","reason":"release Minecraft; no Forge coordinate in official Maven metadata"},
    {"minecraftVersion":"26.3-pre-2","reason":"not a release Minecraft version"}
  ]
}
```

父会话的新增优先顺序可先处理 8 个 Forge 中间版本，再处理 Neo 20.2/20.3/20.5/20.6 和剩余 1.21 补丁，最后与专门负责 26.x 的会话对接。顺序是降低联调成本的建议，不应缩减本轮“尽量多支持”的最终矩阵。

## 9. 未验证点与验收门槛

**已验证**：MC 正式发行集合；每目标的 Maven pin 存在；Forge latest/recommended 区分；全部 33 份 userdev、sources、MCP/NeoForm 绑定；全部 12 份 Forge MDK；关键 FML 解析器/构造器；指定映射和 26.2 选定类的真实签名。

成文后用 JSON 解析器读取第 8 节 fenced block，确认 33 个唯一目标、12 Forge/21 NeoForge、8 beta；逐行与 Mojang Java 声明、Maven 版本表、userdev 的 FML 依赖及 MCP/NeoForm 游戏绑定比对一致。33 个 userdev、33 个 sources 和 12 个 MDK 共 **78 个 ZIP 归档通过 CRC 检查**。这些都是数据/归档静态检查，不是项目测试或构建。

**仍未验证**：

1. 所有候选在本项目中的编译、重映射、Shadow 打包、最终 TOML/字节码检查、安装器及独立服务器运行；本轮完全没有跑构建。
2. Forge 1.17.1 在 FG6、Java 16 工具链及实际服务器运行环境中的完整结果；Java 17 上运行旧 Forge 的兼容性也没有实测。
3. NeoGradle 7.0.192 对 FML 1 两目标的完整开发/生产流程；MDG 对 1.20.2/1.20.3 的完整启动支持。二者不能由 `VersionCapabilities` 的存在推断。
4. 2.0.131 至 2.0.145 每个 MDG 补丁对每个 26.x pin 的最早可用组合；建议固定 2.0.146，不做未经运行验证的“最低插件版本”承诺。
5. FML 3.0.45、4.0.23、4.0.29、9.0.14、9.0.18、10.0.32、10.0.36、11.0.5、11.0.15 的所有解析器源码未分别逐文件比对；这些确切版本均由 userdev 核对，但通用 schema 结论由相应边界版本源码与官方模板支持。需要语言加载器范围放宽时，应进一步检查确切 pin。
6. 26.1/26.1.1/26.1.2 的所有 Minecraft 成员没有重复作完整 `javap` 审计；不能把 26.2 的反汇编结果写成四个游戏版本全部运行验证。四份 NeoForge 自有事件源码则已检查。
7. 26.x 资源/数据包范围 schema 的完整首次引入史；本轮只静态记录 26.2 的实际内置样例，不建议 exporter 无资源需求时主动增加此维护面。
8. 所有最终内嵌依赖、multi-release JAR、日志绑定和 Unix/TCP 行为；包括 tick 指标单位、停止重启、配置重载线程及原版客户端可加入等用户行为。

验收时应对 **33 行逐行记录结果**，失败行保留明确原因，不将“同一模板的代表版本通过”扩写为所有补丁版本已通过。实验性 8 行即便构建和烟测通过，也仍应保留加载器 beta 渠道标记。

## 10. 一手来源与复现索引

### MC 发布清单、映射与服务端

- **[M1]** [Mojang version_manifest_v2.json](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)。本轮按 JSON 解析 `versions[].type/id/url`，随后下载本范围全部 34 个正式 MC 的逐版本 JSON（含没有 Forge 的 1.17）。
- **[M2]** 关键逐版本 JSON：[1.17.1](https://piston-meta.mojang.com/v1/packages/e0e7ab5ed6f55bbd874ef95be3c9356d67e64b57/1.17.1.json)、[1.20.2](https://piston-meta.mojang.com/v1/packages/aaf6fc3b828bc9e44e0ce08a789f7d5708c65cf5/1.20.2.json)、[1.20.3](https://piston-meta.mojang.com/v1/packages/e43b8b01d07e6d39540c771326796a463a0abeba/1.20.3.json)、[1.20.5](https://piston-meta.mojang.com/v1/packages/11dc97f3d6028804fb9e3072c4bb4175b21592fd/1.20.5.json)、[26.1](https://piston-meta.mojang.com/v1/packages/3797316d1961ae0dd7e6f0793e9095b3e814e4a0/26.1.json)、[26.1.1](https://piston-meta.mojang.com/v1/packages/85b9aa10ec2ecef8f401958f4109b71af164bf38/26.1.1.json)、[26.1.2](https://piston-meta.mojang.com/v1/packages/0936ffb5a6dd44735578d5785fa4b0022a2df64c/26.1.2.json)、[26.2](https://piston-meta.mojang.com/v1/packages/3592ebc61c6b6c33bb8228fe5a9e90221df0be68/26.2.json)。其余 URL 从 [M1] 对应条目取得，缓存名为 `mc-<id>.json`。
- **[M3]** 本轮实际读取的官方服务端 JAR：[1.17.1](https://piston-data.mojang.com/v1/objects/a16d67e5807f57fc4e550299cf20226194497dc2/server.jar)、[1.19.3](https://piston-data.mojang.com/v1/objects/c9df48efed58511cdd0213c56b9013a7b5c9ac1f/server.jar)、[1.19.4](https://piston-data.mojang.com/v1/objects/8f3112a1049751cc472ec13e397eade5336ca7ae/server.jar)、[26.2](https://piston-data.mojang.com/v1/objects/823e2250d24b3ddac457a60c92a6a941943fcd6a/server.jar)。仅做 ZIP/JSON/类签名读取，没有执行服务端。
- **[M4]** Mojang mappings 下载 URL 来自逐版本 JSON 的 `downloads.server_mappings.url`，本轮下载并检查了 **1.16.5、1.17.1、1.18、1.18.1、1.19、1.19.1、1.19.3、1.19.4、1.20、1.20.2、1.20.3、1.20.5、1.21.9、1.21.10、1.21.11**，缓存为 `mappings-<id>.txt`。核对类为 `MinecraftServer`、`ServerLevel`、`ResourceKey`、`LevelStorageSource$LevelStorageAccess`。26.x 逐版本 JSON 没有 `server_mappings` 下载项，应读取未混淆归档。

### Forge 发布方

- **[F1]** [Forge 官方 Maven 元数据](https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml)。
- **[F2]** [Forge 官方 promotions_slim.json](https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json)。
- **[F3]** 全部 Forge 归档按下列确切规则下载；`<V>` 替换为第 2 节 `MC-ForgePin`：`https://maven.minecraftforge.net/net/minecraftforge/forge/<V>/forge-<V>-userdev.jar`、同目录的 `forge-<V>-sources.jar`、`forge-<V>-mdk.zip`。直接示例：[1.17.1 userdev](https://maven.minecraftforge.net/net/minecraftforge/forge/1.17.1-37.1.1/forge-1.17.1-37.1.1-userdev.jar)、[sources](https://maven.minecraftforge.net/net/minecraftforge/forge/1.17.1-37.1.1/forge-1.17.1-37.1.1-sources.jar)、[MDK](https://maven.minecraftforge.net/net/minecraftforge/forge/1.17.1-37.1.1/forge-1.17.1-37.1.1-mdk.zip)；[1.19.4 sources](https://maven.minecraftforge.net/net/minecraftforge/forge/1.19.4-45.4.5/forge-1.19.4-45.4.5-sources.jar)。重点条目为 `config.json`、`TickEvent.java`、`PlayerEvent.java`、生命周期类、`ForgeHooks.java`、MDK `build.gradle` / `mods.toml` / `pack.mcmeta`。
- **[F4]** MCP 数据归档规则：`https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/<V>/mcp_config-<V>.zip`，`<V>` 为第 2 节 MCP 表。示例：[1.16.5](https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/1.16.5-20210115.111550/mcp_config-1.16.5-20210115.111550.zip)、[1.17.1](https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/1.17.1-20210706.113038/mcp_config-1.17.1-20210706.113038.zip)。全部读取 `config.json`。
- **[F5]** [1.17.1 Java FML 源码](https://maven.minecraftforge.net/net/minecraftforge/javafmllanguage/1.17.1-37.1.1/javafmllanguage-1.17.1-37.1.1-sources.jar)、[1.17.1 fmlloader 源码](https://maven.minecraftforge.net/net/minecraftforge/fmlloader/1.17.1-37.1.1/fmlloader-1.17.1-37.1.1-sources.jar)。生命周期类本身在 [F3] Forge sources，不在上述语言加载器 JAR。
- **[F6]** [Forge 官方 1.16.x 文档映射说明](https://github.com/MinecraftForge/Documentation/blob/c63fe4fe4164b521926377726815c8ca8dc0cf63/docs/gettingstarted/index.md)。这项规则在历史研究中已有来源，本轮另以实际 MCP/MDK/sources 的类名复核，不以历史文档的旧 pin 作为当前 pin。

### NeoForge / FML 发布方

- **[N1]** [NeoForge 官方 Maven 元数据](https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml)。
- **[N2]** 全部 21 个 NeoForge 归档规则：`https://maven.neoforged.net/releases/net/neoforged/neoforge/<V>/neoforge-<V>-userdev.jar` 和同目录 `neoforge-<V>-sources.jar`，`<V>` 为第 3 节 pin。关键直链：[20.2.93 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.2.93/neoforge-20.2.93-userdev.jar)、[20.2.93 sources](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.2.93/neoforge-20.2.93-sources.jar)、[20.3.8-beta sources](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.3.8-beta/neoforge-20.3.8-beta-sources.jar)、[20.5.21-beta sources](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.5.21-beta/neoforge-20.5.21-beta-sources.jar)、[26.1.0.19-beta userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.1.0.19-beta/neoforge-26.1.0.19-beta-userdev.jar)、[26.1.1.15-beta userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.1.1.15-beta/neoforge-26.1.1.15-beta-userdev.jar)、[26.2.0.76 sources](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.2.0.76/neoforge-26.2.0.76-sources.jar)。
- **[N3]** 全部 21 个 NeoForm 归档规则：`https://maven.neoforged.net/releases/net/neoforged/neoform/<V>/neoform-<V>.zip`，`<V>` 为第 3 节 NeoForm 列。直链：[26.1-1](https://maven.neoforged.net/releases/net/neoforged/neoform/26.1-1/neoform-26.1-1.zip)、[26.2-2](https://maven.neoforged.net/releases/net/neoforged/neoform/26.2-2/neoform-26.2-2.zip)。
- **[N4]** FML 源码规则：`https://maven.neoforged.net/releases/net/neoforged/fancymodloader/<artifact>/<V>/<artifact>-<V>-sources.jar`。本轮读取 `loader` 的 **1.0.16、2.0.17、3.0.18、4.0.44、5.0.8、6.0.18、7.0.13、9.0.2、10.0.14、11.0.16**；另读 FML 1.0.16 的 **`core`、`language-java`、`events`**。关键直链：[FML1 构造器归档](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/language-java/1.0.16/language-java-1.0.16-sources.jar)、[FML1 core](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/core/1.0.16/core-1.0.16-sources.jar)、[FML1 parser](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/1.0.16/loader-1.0.16-sources.jar)、[FML2](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/2.0.17/loader-2.0.17-sources.jar)、[FML3](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/3.0.18/loader-3.0.18-sources.jar)、[FML6](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/6.0.18/loader-6.0.18-sources.jar)、[FML7](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/7.0.13/loader-7.0.13-sources.jar)。
- **[N5]** 官方 MDK：[1.20.2 入口](https://github.com/neoforged/MDK/blob/1.20.2/src/main/java/com/example/examplemod/ExampleMod.java)、[1.20.4 归档入口](https://github.com/neoforged/MDK/blob/archive/1.20.4/src/main/java/com/example/examplemod/ExampleMod.java)、[1.20.4 元数据](https://github.com/neoforged/MDK/blob/archive/1.20.4/src/main/resources/META-INF/mods.toml)、[1.20.5 入口](https://github.com/NeoForgeMDKs/MDK-1.20.5-ModDevGradle/blob/main/src/main/java/com/example/examplemod/ExampleMod.java)、[1.20.5 元数据](https://github.com/NeoForgeMDKs/MDK-1.20.5-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)、[1.21.4 属性](https://github.com/NeoForgeMDKs/MDK-1.21.4-ModDevGradle/blob/main/gradle.properties)、[1.21.5 元数据](https://github.com/NeoForgeMDKs/MDK-1.21.5-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)。这些分支可变，只用作本轮模板证据；加载器最新 pin 以 Maven 为准。例如 26.2 MDK 属性仍是 26.2.0.75，Maven 已是 26.2.0.76。

### 构建工具发布方

- **[G1]** [Gradle 9.1.0 Java 兼容性原始文档](https://github.com/gradle/gradle/blob/v9.1.0/platforms/documentation/docs/src/docs/userguide/releases/compatibility.adoc)，Java 25 的工具链及运行 Gradle 支持都从 9.1.0 开始。
- **[G2]** [ForgeGradle 6.0.54 实际 sources](https://maven.minecraftforge.net/net/minecraftforge/gradle/ForgeGradle/6.0.54/ForgeGradle-6.0.54-sources.jar)，`EnvironmentChecks.java` 明确 Gradle 范围 `[8.1,9.0)`。
- **[G3]** 官方 [26.1 MDK build.gradle](https://github.com/NeoForgeMDKs/MDK-26.1-ModDevGradle/blob/main/build.gradle)、[26.2 MDK build.gradle](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/build.gradle)、[26.2 wrapper](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/gradle/wrapper/gradle-wrapper.properties)、[26.2 入口](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/src/main/java/com/example/examplemod/ExampleMod.java)、[26.2 元数据](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)。
- **[G4]** MDG [插件标记元数据](https://maven.neoforged.net/releases/net/neoforged/moddev/net.neoforged.moddev.gradle.plugin/maven-metadata.xml)、[2.0.146 changelog](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146-changelog.txt)、[2.0.146 sources](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146-sources.jar)、[module](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146.module)。重点源码 `internal/utils/VersionCapabilitiesInternal.java`、`internal/generated/MinecraftVersionList.java`、`dsl/VersionCapabilities.java`。

### 本轮元数据快照校验和

以下 SHA-256 标识本轮下载内容，不替代上游签名或最终发行产物锁定；完整快照在 `/tmp`，不提交到项目。

```text
Forge maven-metadata.xml
39591349420073105e92808c0fb3bbb43b2b59712d483034716f73eaead8f1f7
NeoForge maven-metadata.xml
cb14c69aa09062fc9f13c2d255b2c0f77b4425dd96f73d936367a427567d8838
Mojang version_manifest_v2.json
f371320e412e4fe1a33f10a43ead9b4c28539598ef58c60664e0472f1b6c3e09
Forge promotions_slim.json
9f4ae0fe1c4607b5a575bab08d75d1ff491fd94315231d138a69c143e7455010
```
