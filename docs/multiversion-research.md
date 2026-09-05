# Forge Exporter 多版本研究

研究日期：**2026-09-05 UTC**。范围：仅基于现有 Forge 1.20.1 exporter、官方项目文档/源码、发布方 Maven 产物，以及 Mojang 清单/映射进行研究。**未执行任何 Gradle 构建、编译测试、游戏启动或集成测试。**以下建议是实施候选方案，不是经过测试的兼容性声明。

**仓库基线：**下文对本地代码的观察描述的是研究开始时检查的原始 1.20.1 目录结构，对应提交 `307dd3f0e6e56f336ec910b1a0a5690f90031366`。最终核查前，其他位置出现了并行实施的修改；这些修改保持原样，不在本文审查范围内。文中“当前” exporter 指该初始基线，而非持续变化的工作树。

## 1. 决策摘要

建议采用有限的初始矩阵，生成**八个独立构建的产物**：

- Forge：Minecraft **1.16.5、1.18.2、1.19.2、1.20.1**。
- NeoForge：Minecraft **1.20.4、1.21.1、1.21.8、1.21.11**。
- 使用运行于 **JDK 21 的 Gradle 8.14.5** 作为统一构建运行环境，各项目分别使用 Java **8 / 17 / 21** 编译及游戏启动工具链。
- 四个 Forge 项目使用 **ForgeGradle 6.0.36**，四个 NeoForge 项目使用 **ModDevGradle 2.0.146**。在此环境中未能获取 ForgeGradle 的确切 Maven 产物；其固定版本仍属暂定，依据是上游构建脚本中的明确引用。NeoForge 和 ModDevGradle 产物已获取并检查。
- 保持用户指定的加载器边界：新增 **1.20.2 及以后**的任何 Minecraft 版本时，目标应为 NeoForge，而非 Forge。这是加载器选择规则，不是对所有中间 Minecraft 发行版的支持承诺。除非实际部署需要，否则暂缓 1.20.2 本身。
- 将 **26.1.2 / 26.2** 留待单独扩展：它们确实是稳定发行版，但需要 Java 25，超出了建议的 Gradle 8 运行环境所正式支持的 Java 工具链范围。不要将 1.21.11 称为当前最新的 Minecraft 发行版。

此选择基于工程判断：保留明确要求的四个 Forge 目标，覆盖 NeoForge 的 Java 17 和 Java 21 过渡，并在较新的启动/类路径变更前后各选取代表版本，避免将每个游戏补丁都变成发布义务。这不是对整合包实际流行度或上游 LTS 状态的声明。

## 2. 固定版本矩阵与发行证据

### 初始目标

| Minecraft | 加载器坐标 / 建议固定版本 | 游戏 JDK 与模组字节码 | `META-INF/` 下的元数据文件 | 构建插件 |
| --- | --- | --- | --- | --- |
| 1.16.5 | `net.minecraftforge:forge:1.16.5-36.2.42` | 8 / 类文件主版本 52 | `mods.toml` | ForgeGradle 6.0.36 |
| 1.18.2 | `net.minecraftforge:forge:1.18.2-40.3.0` | 17 / 61 | `mods.toml` | ForgeGradle 6.0.36 |
| 1.19.2 | `net.minecraftforge:forge:1.19.2-43.5.0` | 17 / 61 | `mods.toml` | ForgeGradle 6.0.36 |
| 1.20.1 | `net.minecraftforge:forge:1.20.1-47.4.2` | 17 / 61 | `mods.toml` | ForgeGradle 6.0.36 |
| 1.20.4 | `net.neoforged:neoforge:20.4.251` | 17 / 61 | `mods.toml` | ModDevGradle 2.0.146 |
| 1.21.1 | `net.neoforged:neoforge:21.1.249` | 21 / 65 | `neoforge.mods.toml` | ModDevGradle 2.0.146 |
| 1.21.8 | `net.neoforged:neoforge:21.8.54` | 21 / 65 | `neoforge.mods.toml` | ModDevGradle 2.0.146 |
| 1.21.11 | `net.neoforged:neoforge:21.11.45` | 21 / 65 | `neoforge.mods.toml` | ModDevGradle 2.0.146 |

**各固定版本的可信度有意作了区分。**四个 NeoForge 固定版本均存在于官方 Maven 元数据中；它们的 `userdev` 和 `sources` JAR 已下载并检查。1.21.1 和 1.21.11 的固定版本也与各自当前官方 MDK 一致。Forge 47.4.2 是仓库已有的固定版本。其余 Forge 固定版本是具体且保守的候选项，**并非本次刚验证过的 Maven 下载，也不是对最新/推荐状态的声明**：Forge 的 Maven、promotions JSON 和文件页面均返回 HTTP 403。官方源码有 `40.3` 和 `43.5` 标签；`36.2` 之后的第 42 个提交是 `54233da14c9ae556d596c3df41a97f367b8d6e5d`，与源码按标签偏移量计算版本的方案一致。源码与版本的对应关系不能证明产物已成功发布。在实施锁文件前，应向发布方重新核查这四个 Forge 坐标。[F1][F2][F3][F4]

已获取的 NeoForge userdev 配置将每个固定版本绑定到以下 Minecraft 转换数据和 FML 运行时，而非依靠版本名称猜测：

| NeoForge 固定版本 | `config.json` -> `mcp` / NeoForm | FML `loader` 依赖 |
| --- | --- | --- |
| 20.4.251 | `1.20.4-20240627.114801` | 2.0.17 |
| 21.1.249 | `1.21.1-20240808.144430` | 4.0.44 |
| 21.8.54 | `1.21.8-20250717.133445` | 9.0.18 |
| 21.11.45 | `1.21.11-20251209.172050` | 10.0.36 |

这些值来自 [N2] 链接的实际发布方归档。指定加载器版本后，不要独立替换成其他 NeoForm 版本。

### 后续与暂缓目标

实时 NeoForge 元数据中的值为 `lastUpdated=20260904081257`。Mojang 实时清单报告的正式版为 **26.2**，快照版为 **26.3-pre-2**。Maven 顶层 `release` 为 **26.1.2.103**，尽管更新的 Minecraft 版本线 **26.2** 已有 **26.2.0.76**。因此，应先选择 Minecraft 版本线，再检查其稳定版本；全局 Maven `release` 不能可靠回答“最新 Minecraft 目标是什么”。这里的稳定版指正式发行的 Minecraft ID，搭配不含 alpha/beta/RC 后缀的加载器版本，并不保证所有模组都能运行。[N1][J1]

| Minecraft | 观察到的 NeoForge 稳定固定版本 | JDK | 建议 |
| --- | --- | --- | --- |
| 1.20.2 | 20.2.93 | 17 | 可选的明确下界目标；其 universal JAR 仍包含 `mods.toml`。不要默认宣称 1.20.4 已覆盖它。 |
| 1.21.4 | 21.4.157 | 21 | 暂缓的额外小版本，按部署需求添加。 |
| 1.21.5 | 21.5.98 | 21 | 暂缓的额外小版本。 |
| 1.21.8 | 21.8.54 | 21 | 纳入：作为 1.21.9 类路径变更前的较新代表目标。 |
| 1.21.10 | 21.10.64 | 21 | 暂缓；1.21.11 覆盖初始选择中较新的 API 系列，不代表与 1.21.10 二进制兼容。 |
| 1.21.11 | 21.11.45 | 21 | 纳入：所选 Java 21 目标中最新的版本；下文列出具体的标识符和启动差异。 |
| 26.1.2 | 26.1.2.103 | 25 | 单独扩展；已获取 userdev 归档，NeoForm 为 `26.1.2-1`，FML 为 11.0.15。 |
| 26.2 | 26.2.0.76 | 25 | 当前稳定游戏目标，单独扩展；已获取 userdev 归档，NeoForm 为 `26.2-2`，FML 为 11.0.16。 |

26.2 官方 MDK 使用 ModDevGradle 2.0.146、Java 25 和 Gradle 9.2.1。MDG 变更日志记录了 2.0.131 开始支持未混淆的 Minecraft。与所选 1.x 发行版不同，Mojang 的 26.x 清单没有 `server_mappings` 下载项。不要将 Forge 的 SRG 重混淆流水线复用于这一新系列。[N2][G3][J2]

## 3. 统一 Gradle 运行环境与多套游戏工具链

### 建议的插件组合

| 组件 | 精确建议 | 已核实证据与限制 |
| --- | --- | --- |
| Gradle 发行版 | **8.14.5** | Gradle 官方发行 API 已列出；是比仓库当前 8.13 更新的 8.x 补丁版本。 |
| Gradle 守护进程 JDK | **21** | Gradle 从 8.5 起支持运行于 Java 21；这与游戏/编译器 JDK 不同。 |
| Forge 插件 | `net.minecraftforge.gradle` **6.0.36** | 上游 1.16.x 构建明确要求 `[6.0.36,6.2)`。FG6 源码检查 Gradle `>=8.1` 且 `<9.0`。确切产物是否可获取，仍需完成此前受阻的发布方核查。 |
| NeoForge 插件 | `net.neoforged.moddev` **2.0.146** | 发布方插件标记、模块、二进制及源码 JAR 均存在。二进制引导代码明确检查 Java 17+ 和 Gradle 8.8+。包含 1.20.4 兼容支持。 |
| 依赖打包（若保留此设计） | `com.gradleup.shadow` **8.3.6** | 官方带版本 README 列出 Shadow 8.3+ 配合 Gradle 8.3+。它替换仓库旧插件 ID/版本 7.1.2；依赖打包后的生产产物仍需验证。 |

来源：[G1][G2][G3][G4][G6]。这是**文档约束的交集**，不是所有插件在此仓库中成功共存的证明。实施时应验证插件解析和每个发布任务。运行于 JDK 21 的 8.14.5 守护进程仍须使用 Java 8 启动 1.16.5、Java 17 启动 1.18.2 至 1.20.4，以及 Java 21 启动所选 1.21.x 项。

**对上游 README 中误导性内容的重要更正：**MDG README 的示例注释仍声称只支持 NeoForge 21.0.x 之后的版本。已发布变更日志记录了 **2.0.68-beta：“修复 1.20.4 兼容性”**，而已合并的上游 PR #212 明确了 1.20.5 之前所需的处理：特殊的 client-extra 命名、将 Minecraft 放入旧类路径，以及 `MOD_CLASSES`。已发布的 2.0.146 源码保留了这些能力处理。因此，**1.20.4 并不迫使项目使用第三种构建插件**。应优先依据已发布变更日志、已合并补丁和发行源码，而不是那条过时的示例注释。[G3]

备选方案与约束：

- **NeoGradle** 仍是 NeoForge 1.20.4 的有效替代方案。其归档官方 MDK 使用 `net.neoforged.gradle.userdev` **7.0.97**；**7.0.192** 是可获取的较新候选版本，其模块元数据声明 Java 17 和 Gradle 插件 API **8.13**，适配 8.14.5 运行环境。它的 DSL 是 `implementation "net.neoforged:neoforge:20.4.251"` 加 `runs { ... }`，而非 FG 的 `minecraft(...)` 依赖。不要在未检查不同要求前盲目使用当前 NeoGradle 7.1.38。[G5]
- **MDG Legacy Forge**（`net.neoforged.moddev.legacyforge`，发行版本号相同）的文档范围是 Minecraft **1.17 至 1.20.1**，不包括 1.16.5。它可以在较新的三个 Forge 项中替代 FG，但不能消除最旧目标对 FG 的需求。初期四个目标均保留 FG，以免再引入一次 DSL 迁移。[G3]
- **26.x 与受支持的运行环境交集冲突。**Gradle 从 **9.1.0** 起才正式支持 Java 25 工具链和守护进程执行；FG6 拒绝 Gradle 9。JDK 21 守护进程搭配 JDK 25 工具链，不能消除这一官方工具链支持限制。未来可选方案是分别编排不同 Gradle 运行环境，或单独研究更新的 Forge 构建流水线。禁用 FG 版本保护不是兼容性解决方案。[G1][G2][J2]
- 统一运行环境不等于单一项目/源码集。MDG 允许每个 Gradle 项目启用一个 Minecraft/NeoForge 版本。应为每个版本提供独立的依赖、生成资源、运行目录和产物名称。根聚合项目不要应用游戏加载器插件。[G3]

### 对打包的影响

Forge 1.16.5 至 1.20.1 必须发布**经过 SRG 重混淆的最终依赖打包 JAR**，而非使用命名符号的开发 JAR。仓库已经配置 `reobfShadowJar`；Forge 项目应保留此执行顺序。MDG Legacy 则使用 `obfuscation.reobfuscate(tasks.named('shadowJar'), sourceSets.main)`。所选 NeoForge 目标使用命名 Minecraft API，**不应**继承 FG 的 `reobfShadowJar` 任务。[G3][F5]

MDG 支持 `jarJar` 内嵌；仅有 `implementation` 不会将库打包进去。若保留 Shadow，应显式包含公共代码输出和所选库配置，并保留服务描述符。不要内嵌 Minecraft、Forge、NeoForge 或 FML。对于开发中的外部非模组库，MDG 文档要求 **1.21.8 及更早版本**使用 `additionalRuntimeClasspath`；从 **1.21.9** 起，普通运行时依赖不再需要它，已发布变更日志还明确记录禁止在较新目标上设置该项。生产打包和开发类路径是两项独立职责。[G3]

userdev 运行配置展示了一项具体启动变化：21.1.249 使用 `cpw.mods.bootstraplauncher.BootstrapLauncher`，启动目标为 `forgeserverdev`；21.8.54 仍使用该启动器，但目标为 `neoforgeserverdev`；21.11.45 则直接使用 **`net.neoforged.fml.startup.Server`**，`modules` 列表为空，并声明 `features.noLegacyClasspath=true`。应让固定版本插件读取这些配置，而非共享硬编码的启动目标/JVM 模块参数。[N2]

## 4. 具体加载器 API 差异

### 事件与构造

| 接口项 | Forge 1.16.5 | Forge 1.18.2 | Forge 1.19.2 / 1.20.1 | NeoForge 1.20.4 | NeoForge 1.21.1 / 1.21.8 / 1.21.11 |
| --- | --- | --- | --- | --- | --- |
| 模组注解 | `net.minecraftforge.fml.common.Mod` | 相同 | 相同 | `net.neoforged.fml.common.Mod` | 相同的 NeoForge 注解 |
| 游戏事件总线 | `MinecraftForge.EVENT_BUS` | 相同 | 相同 | `net.neoforged.neoforge.common.NeoForge.EVENT_BUS` | 相同的 NeoForge 游戏事件总线 |
| 订阅者注解 | `net.minecraftforge.eventbus.api.SubscribeEvent` | 相同 | 相同 | `net.neoforged.bus.api.SubscribeEvent` | 相同的 NeoForge 注解 |
| 启动完成事件 | `net.minecraftforge.fml.event.server.FMLServerStartedEvent` | `net.minecraftforge.event.server.ServerStartedEvent` | 与 1.18.2 相同 | `net.neoforged.neoforge.event.server.ServerStartedEvent` | 与 Neo 1.20.4 相同 |
| 开始停机 | 同一旧包中的 `FMLServerStoppingEvent` | `event.server` 中的 `ServerStoppingEvent` | 相同 | NeoForge `event.server.ServerStoppingEvent` | 相同 |
| 停机完成 | `FMLServerStoppedEvent` | `ServerStoppedEvent` | 相同 | NeoForge `ServerStoppedEvent` | 相同 |
| tick 订阅 | `net.minecraftforge.event.TickEvent.ServerTickEvent` | 相同 | 相同 | `net.neoforged.neoforge.event.TickEvent.ServerTickEvent` | `net.neoforged.neoforge.event.tick.ServerTickEvent.Pre` / `.Post` |
| tick 阶段 | `event.phase == TickEvent.Phase.START/END` | 相同 | 相同 | 阶段检查相同，导入 NeoForge 类 | 这些类没有阶段枚举；通过事件子类型选择阶段 |
| 从 tick 获取服务器 | **没有 `getServer()`** | **没有 `getServer()`** | `event.getServer()` | `event.getServer()` | `event.getServer()` |
| 登录/退出事件 | `net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent` / `.PlayerLoggedOutEvent` | 名称相同 | 名称相同 | `net.neoforged.neoforge.event.entity.player.PlayerEvent` 中对应的嵌套类 | 相同的 NeoForge 事件 |
| 玩家访问方法 | **`event.getPlayer()` -> `PlayerEntity`** | **`event.getPlayer()` -> `Player`** | **`event.getEntity()` -> `Player`** | `event.getEntity()` | `event.getEntity()` |

来源：对应版本的官方 Forge 事件及容器源码 [F6]，确切 NeoForge 源码 JAR 条目 [N2]。不能仅靠修改导入语句，就将较新的访问方法和 tick 服务器获取方式回移到旧版本。

**入口点/配置注册：**

- Forge 1.16.5：提供 public 无参构造函数。其 FML 容器调用 `Class.newInstance()`。通过 `net.minecraftforge.fml.ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, spec)` 注册 `ForgeConfigSpec`。
- Forge 1.18.2：同样提供无参构造函数；源码使用 `getDeclaredConstructor().newInstance()`。配置使用 `ModLoadingContext.get()`，模组总线监听器使用 `FMLJavaModLoadingContext.get().getModEventBus()`。
- Forge 固定版本 43.5.0 和 47.4 系列支持接受 `FMLJavaModLoadingContext` 的构造函数，并可回退到无参构造。因此，当前仓库注入上下文的构造函数不是适用于 1.16.5/1.18.2 的通用模板。为每个版本提供入口点，比运行时探测构造函数更简单。[F6]
- NeoForge 1.20.4：按其官方 MDK 使用 `public ForgeExporter(IEventBus modBus)` 和 `net.neoforged.fml.ModLoadingContext.get().registerConfig(...)`。FML 2.0.17 也支持注入 `ModContainer`，但**没有后来的 `ModContainer.registerConfig` API**。[N3]
- NeoForge 1.21.1 及所选较新目标：使用 `public ForgeExporter(IEventBus modBus, ModContainer container)` 和 `container.registerConfig(ModConfig.Type.COMMON, spec)`。导入项为 `net.neoforged.bus.api.IEventBus`、`net.neoforged.fml.ModContainer`、`net.neoforged.fml.config.ModConfig`；将 `ForgeConfigSpec` 替换为 `net.neoforged.neoforge.common.ModConfigSpec`。[N3][N4]

上述所有服务器生命周期、tick 和玩家事件都属于**游戏事件总线**。配置加载/重载事件属于**模组事件总线**：NeoForge 的 `net.neoforged.fml.event.config.ModConfigEvent` 实现了 `IModBusEvent`。应在构造期间接入监听器，并分发给活动的 exporter 服务；仅将服务注册到游戏事件总线，无法收到配置重载。[N3][N4]

上述每个生命周期事件都暴露 `getServer()`。在 `Started` 时保存服务器引用，在 `Stopping` 时释放 HTTP 资源，并最迟在 `Stopped` 时清空服务器所属状态。尽管当前 `ForgeExporter.java` 的注释如此描述，`Stopping` **并不表示**“服务器已完全停止”。对于 1.16.5/1.18.2，应使用已保存的服务器处理 tick，而非调用不存在的 tick 事件访问方法。初始启动 tick 可能早于 `Started`，因此启动前回调必须能安全地不执行操作。[F6][N2]

### 保持 tick 含义

当前 `CommonUtils` 只统计服务端 **START** 事件。应保持每个服务端 tick 一次回调：在 Forge/Neo 1.20.4 上过滤具体的分阶段服务器事件，在较新 NeoForge 上仅订阅 `Pre`。将 `Pre` 和 `Post` 都接入 TPS 计数器会使计数翻倍。注册世界 tick 事件统计的是维度数，而非服务端 tick 数。

分阶段事件上的 `haveTime()` 和较新 NeoForge 事件上的 `hasTime()` 是布尔值时间预算检查，**不是实测 tick 耗时**。对于耗时，应使用下文针对版本的服务器缓冲区适配器。从 Pre 到 Post 的 `System.nanoTime()` 时间跨度采用了不同的测量边界，不应在未说明的情况下替换现有指标。已检查的 NeoForge 20.4.251 Minecraft 补丁将 Post 放在原版 tick 时间记录之后。[N2]

## 5. 影响这些指标的 Minecraft API 与映射差异

1.16.5 Forge 文档明确说明，官方映射提供的是**方法/字段名**，官方**类名仅从 1.17 起使用**。不要直接将 Mojang 1.16.5 映射类名复制到 Forge 1.16.5 导入中。它使用 MCP 类名，如 `net.minecraft.world.server.ServerWorld`、`net.minecraft.entity.player.ServerPlayerEntity`、`net.minecraft.entity.player.PlayerEntity` 和 `net.minecraft.util.RegistryKey`。所选较新目标则使用现代包中的 `ServerLevel`、`ServerPlayer`、`Player` 和 `ResourceKey`。[F5][F6]

| Exporter 接口项 | 所需适配 |
| --- | --- |
| `CommonUtils.getTickTimesNanos()` | 当前 1.20.1 代码读取 **`server.tickTimes`**，不使用反射。Mojang 映射显示 1.16.5/1.18.2 有 `tickTimes`；后来的 NeoForge 1.20.4/1.21.1/1.21.8/1.21.11 暴露 **`server.getTickTimesNanos()`**，底层为 `tickTimesNanos`。应将其封装在版本适配器之后。 |
| tick 平均值 API | 旧映射暴露返回毫秒值的 `getAverageTickTime()`；已检查的较新版本暴露 `getAverageTickTimeNanos()` 和 `getCurrentSmoothedTickTime()`。不要混用它们或意外改变单位。 |
| 维度指标标签 | 截至所选 1.21.8：**`world.dimension().location().getNamespace()/getPath()`**。在 **1.21.11** 中，`ResourceLocation` 改为 **`net.minecraft.resources.Identifier`**，`ResourceKey.location()` 改为 **`identifier()`**。该版本应使用 **`world.dimension().identifier().getNamespace()/getPath()`**。 |
| 玩家 | 现代版本保留 `server.getPlayerList().getPlayers()`、`player.getUUID()` 和 `player.getName().getString()`。1.16.5 使用旧玩家类导入。已检查的 Mojang 映射保留了这些方法名。UUID 和字符串快照足够时，不要在共享代码中引入对 authlib `GameProfile` 实现的依赖。 |
| 世界玩家数 | 已检查的游戏映射均存在 `world.getPlayers(p -> true).size()` 或 `world.players().size()`；将旧世界类型放入 1.16 适配器。 |
| 已加载区块 | 已检查的新旧映射中均存在 `world.getChunkSource().getLoadedChunksCount()`。应向指标层返回基本类型快照，而非实时区块管理器。 |
| 实体 | 当前代码将 `world.getEntities()` 强制转换为 `LevelEntityGetterAdapter`，并访问通过 AT 暴露的 `visibleEntities`。这一内部实体管理器类型不是可移植到 1.16.5 的 API。优先在服务端线程适配器中统计 **`world.getAllEntities()`**；已检查的映射在 1.16.5 至 1.21.11 中均暴露该方法。复杂度为 O(实体数)，因此应有计划地采样，而非每次 HTTP 抓取都遍历。 |
| 世界磁盘路径 | 当前代码通过 AT 访问受保护的 `server.storageSource`。映射后的 `getDimensionPath(...)` 在 **1.16.5 返回 `java.io.File`**，而在 **1.18.2 及已检查的较新目标中返回 `java.nio.file.Path`**；旧版需要 `.toPath()`。将路径查找保留在加载器/版本局部，或在替换前验证公共维度目录辅助方法。 |
| 访问转换器 | 现有 `f_156940_`、`f_129744_` 和档案缓存条目是面向 1.20.1 SRG 的细节。不要将该 AT 原样共享给 1.16.5 或使用命名符号的 NeoForge 目标。MDG 支持 `validateAccessTransformers = true`；公共 API 替代旧访问方式后，应移除过时 AT 条目。 |

一手证据：直接下载的 Mojang 服务端映射 [J3]、Forge 映射策略 [F5]、已检查的本地源码，以及 MDG AT 文档 [G3]。映射可以确认符号/签名，但不能确认访问修饰符或线程安全；最终编译和独立服务器检查仍必不可少。

**快照/生命周期建议：**在服务端线程上采集基本类型值及玩家 UUID/名称记录，向 Jetty 抓取线程发布不可变快照，并在每个服务器实例上重置它们。当前静态 `TickDurationCollector.tickDurationReference` 会无限期保存第一个服务器的数组；它不能跨越停止/启动继续存在并指向旧世界。没有明确的不可用/预热策略时，不要将全零预热槽位或占位值 `-1` 表述为有意义的耗时分布。这些是根据当前代码推导的适配要求，不是上游保证。

已检查的 Minecraft 1.20.4 及较新映射具有 `tickRateManager()`。因此应记录 `tps` 表示每实际秒观测到的主循环回调次数，还是 freeze/step/sprint/自定义速率下的有效模拟 tick 数。当前采集器每 40 次回调采样，数据到来前默认为 20；移植过程中不要悄然重新解释其含义。[J3]

## 6. 每个产物必须单独生成元数据

当前 `mods.toml` 声明 `modId="forgeexporter"`，但使用了不同的键 **`[[dependencies.forge-exporter]]`**。它还硬编码了加载器/Forge `[38,)` 和 Minecraft `[1.20,1.21)`，而 `gradle.properties` 声明了另一个宽泛的 Minecraft 范围，`build.gradle` 中又没有相应的 `processResources` 属性展开。仅更新属性无法修复这些元数据。

| 目标 | 具体元数据策略 |
| --- | --- |
| Forge 1.16.5 | `mods.toml`、`modLoader="javafml"`、`loaderVersion="[36,)"`；`[[dependencies.forgeexporter]]`、`modId="forge"`、`mandatory=true`；Minecraft `versionRange="[1.16.5]"`。 |
| Forge 1.18.2 / 1.19.2 / 1.20.1 | 相同结构，语言加载器下界分别为 40 / 43 / 47，采用精确的所选 Minecraft 版本及对应 Forge 依赖。 |
| NeoForge 1.20.4 | **`mods.toml`**，不是 `neoforge.mods.toml`；`modLoader="javafml"`，使用归档 MDK 的 **`loaderVersion="[2,)"`**；依赖 `modId="neoforge"`、**`type="required"`**，Minecraft `[1.20.4]`。 |
| NeoForge 1.21.1 | **`neoforge.mods.toml`**；`modLoader="javafml"`，当前 1.21.1 MDK 使用 **`loaderVersion="[1,)"`**；依赖使用 `type="required"`，Minecraft `[1.21.1]`。 |
| NeoForge 1.21.8 / 1.21.11 | `neoforge.mods.toml`；当前官方模板**省略 `modLoader` 和 `loaderVersion`**。应遵循这些模板，而非复制旧的“必需”注释。保留必需的 NeoForge 依赖及精确 Minecraft 依赖。 |

来源：官方 MDK 和版本化文档 [N3][N4]，确切 FML 解析器源码 [N5]。在 FML 2.0.17 中，旧 `mandatory` 依赖键具有已弃用的回退处理，并可能导致开发环境加载错误；即使 NeoForge 1.20.4 也应使用 `type`。FML 10 的加载器选择能处理未指定加载器元数据的情况，与 1.21.11 模板一致。NeoForge 版本、FML 运行时版本和接受的语言加载器范围是不同概念；**不要仅因 NeoForge 为 21.x 就设置 `loaderVersion="[21,)"`**。官方文档/模板本身也有过时的数字注释，因此应依据实际固定版本加载器的行为和模板属性。

初期设置精确游戏约束（`[1.21.1]` 等）。加载器依赖在首次验证时可以使用精确固定版本；只有测试后，才扩大为有界且经过测试的版本系列。元数据范围不能替代对其允许的所有版本的支持。依赖键始终使用 **`forgeexporter`**，一致地展开模组版本，并检查打包后的 TOML，而不只是源码模板。

**仅服务端行为：**依赖的 `side="SERVER"` 描述的是该依赖何时适用；它不会让模组变成仅服务端模组，也不能确立客户端可选安装。Forge 1.16.5 官方的 `ExtensionPoint.DISPLAYTEST` 示例通过接受谓词注册 `FMLNetworkConstants.IGNORESERVERONLY`。NeoForge 1.20.4 MDK 为仅服务端模组记录了 `displayTest="IGNORE_SERVER_VERSION"`。不要将该旧设置盲目移植到较新的 NeoForge 模板中。应明确测试未修改的客户端能否加入，并确保游戏/服务端生命周期处理器不引用仅客户端类。是否应在集成服务器中运行 exporter，需要单独决定。[F7][N3]

## 7. Forge 1.16.5：Java 8 与现代依赖限制

### 实际不兼容之处

Forge 1.16.x 文档和 Mojang 1.16.5 清单指定 **Java 8**。近期官方 1.16.x 源码回移了 ForgeGradle 6 支持和 Java 8 工具链；这更新的是构建系统，**不是游戏受支持的运行时约定**。不要仅为保留 Jetty 12，就要求服务器运维人员在 Java 17 上运行这个旧加载器。现代 JVM 启动/模块/旧加载器兼容性属于另一个不受支持运行时的独立研究，不是 Java 8 支持的证据。[F5][F8][J1]

| 现有依赖/API | 证据 | 影响 |
| --- | --- | --- |
| Jetty **12.0.23** | 官方 POM 要求 JDK 17+；已下载 `jetty-server` 的 `Server.class` 主版本为 **61**。 | 无法在 Java 8 上加载。包名重定位或 `targetCompatibility=8` 不会改写依赖字节码。 |
| `UnixDomainSocketAddress` | JDK API 在 **16** 中引入。当前 `MetricsServer` 直接导入它，并使用 Jetty 的 Unix 连接器。 | 运行时操作系统检查或 `catch (Exception)` 不能让源码在 Java 8 下编译；缺失类的链接错误也不是普通异常。 |
| `Stream.toList()` | `ForgeExporter` 使用的 JDK 16 API。 | 在 Java 8 代码中替换为合适的收集器。 |
| `List.of(...)` | 指标类使用的 JDK 9 API。 | 公共/旧版代码中使用 Java 8 的集合构造方式。 |
| `Path.of(...)` | `MetricsServer` 使用的 JDK 11 API。 | Java 8 代码中使用 `Paths.get(...)`。 |
| Micrometer **1.15.1** | 官方 README 表示除特定模块外支持 Java 8+。已下载 `micrometer-core` 的普通类和 `PrometheusMeterRegistry.class` 主版本为 **52**。 | **不要声称 Micrometer 1.15 要求 Java 17。**本研究未证明必须降级 Micrometer。 |
| Prometheus 客户端 | Micrometer registry POM 将 `prometheus-metrics-core`、tracer-common 和 exposition-formats 固定为 **1.3.8**。已下载核心 `Gauge.class` 主版本为 **52**。 | 核心证据表明兼容 Java 8，但仍须完整审计已解析的传递依赖/服务加载。 |
| 日志 | Jetty 12.0.23 的 POM 将 SLF4J 固定为 **2.0.17**；本仓库从打包依赖中排除了 SLF4J，并有使用 Lombok `@Slf4j` 的类。旧版 Forge 源码引用了较旧的日志桥接。 | 不要假定每个加载器都提供相同的 SLF4J API/提供者。应检查实际旧版运行时依赖图，避免打包重复的加载器日志实现。 |

来源：[D1][D2][D3][D4]。字节码检查是静态归档检查，**不是编译或执行测试**。多版本条目及可选/传递依赖需要单独审查；检查少数根类不能认证最终包含全部依赖的 JAR。

### 建议的旧版依赖策略

1. 使指标累积/注册表代码真正兼容 Java 8，公共接口中不含 Minecraft、加载器、Jetty 或 Unix 域 JDK 类型。在审计完整内嵌依赖图的同时，暂时保留 Micrometer 1.15.1。
2. 为 1.16.5 引入兼容 Java 8 的**仅 TCP HTTP 传输实现**。围绕 JDK `com.sun.net.httpserver.HttpServer` 的小型适配器，是指标端点的实用候选方案。应验证内容类型、状态/错误处理、gzip 要求及正常关闭。这是不同的传输实现，而非替换 Jetty 版本。
3. 如需为 Java 17/21 产物保留 Jetty 12，应将其置于该传输接口之后。`UnixDomainServerConnector` 和 `UnixDomainSocketAddress` 仅放在现代源码/依赖路径中。
4. 旧版应明确拒绝并说明请求使用 Unix 域套接字的情况，或提供外部 Unix 套接字到回环 TCP 的代理。不要默默宣称 Java 8 支持现代 Unix 传输实现。原生 Unix 库会增加打包/平台义务，应单独决策。
5. 避免仅为保留类名而采用已过时的 Java 8 Jetty 分支：旧 Jetty 处理器 API 与仓库 Jetty 12 的 `Handler.Abstract` / 请求-响应-回调约定不同，其生命周期/安全支持也需要单独评估。

对于仅 Java 8 的代码，使用 Java 8 编译器/工具链，或在合适的较新编译器中使用 `--release 8`，并检查所有打包类/依赖是否适配该运行时。仅在现有 Java 17 实现上设置 source/target 字节码标志并不足够。现代游戏适配器仍可编译为 Java 17/21，同时使用 Java 8 公共 JAR。[G2][D3]

## 8. 可实施的边界与验证门槛

以下是建议的后续结构，并非本研究已作出的修改：

- **公共 Java 8 代码：**指标名称/标签、聚合、不可变玩家/世界/tick 快照、注册表生命周期，以及小型 HTTP 传输接口。跨边界使用基本类型值、UUID、字符串和 Java 8 集合。
- **版本适配器：**加载器构造/配置接线、生命周期/tick/玩家订阅、Minecraft 读取、维度标签/路径查找，以及不可避免的 AT。按需区分 1.16.5、1.18.2、基于阶段的较新 Forge/NeoForge、拆分 tick 事件的 NeoForge，以及 1.21.11 标识符处理。仅在签名和生命周期行为确实一致时共享源码。
- **传输实现：**Java 8 TCP 传输实现和现代 Jetty TCP/Unix 传输实现。打包必须从 Java 8 产物中排除现代实现/依赖，而不只是避免调用它。
- **每目标资源/构建：**精确的加载器/游戏依赖、生成的元数据、目标专用 AT、工具链和最终产物分类标识。优先采用小型显式 Gradle 子项目，而非运行时反射兼容层。

将任何一项提升为受支持状态之前，实施必须通过以下全部门槛：

1. 从发布方 Maven 解析建议的固定版本；尤其确认四个暂定 Forge 产物和 ForgeGradle 6.0.36。锁定依赖/校验和，并将源码证据与这些确切归档对应起来。
2. 验证单次根 Gradle 8.14.5 调用能在 JDK 21 上配置所有项目；分别验证所选 Java 8/17/21 编译器和游戏启动器。插件版本约束本身不能证明成功共存。
3. 编译并检查**每个最终发行 JAR**，而不只是公共代码。验证元数据、需要时的重混淆、服务、内嵌传递依赖和字节码级别。
4. 在预期游戏 JDK 上运行已安装独立服务器的冒烟测试，而不只是在 IDE 中启动：端点绑定/抓取、gzip/内容类型、配置重载、tick 节奏/耗时单位、在线玩家、区块/实体/世界指标及停机。
5. 测试加入/退出/重新加入、适用时在同一 JVM 内停止/启动、无重复仪表指标/监听器、陈旧 tick 缓冲区、传输端口释放，以及原版客户端加入。
6. 测试现代 Unix 套接字及明确的旧版行为；在支持的版本上测试自定义 tick 速率/freeze/step。HTTP 线程上的快照读取不得访问实时可变的 Minecraft 集合。

**剩余研究限制：**未实证建立插件组合或运行时兼容性；Forge 产物端点受阻；未解析完整的日志/Prometheus 传递依赖图；未穷尽审计后续 26.x 原版 API；源码符号证据不能替代最终访问转换器和独立服务器验证。本次研究仅新增了这份研究文档。

## 9. 一手来源

### Forge

- [F1] 尝试访问的发布方端点，**在此环境中均为 HTTP 403**：[Forge Maven 元数据](https://maven.minecraftforge.net/net/minecraftforge/forge/maven-metadata.xml)、[promotions JSON](https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json)、[1.16.5 发行列表](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.16.5.html)。未将它们视为已成功验证的发行列表。
- [F2] 官方源码：[40.3 标签](https://github.com/MinecraftForge/MinecraftForge/tree/40.3)、[43.5 标签](https://github.com/MinecraftForge/MinecraftForge/tree/43.5)、[36.2 比较 API](https://api.github.com/repos/MinecraftForge/MinecraftForge/compare/36.2...1.16.x)、[与 36.2.42 相关联的源码提交](https://github.com/MinecraftForge/MinecraftForge/commit/54233da14c9ae556d596c3df41a97f367b8d6e5d)。该分支还有更晚的提交；不要将分支头等同于所选固定版本。
- [F3] 官方 [1.16.x build.gradle](https://github.com/MinecraftForge/MinecraftForge/blob/b3426008d3c3a256fcfaf9d780682c45ab1d1fdb/build.gradle)，包含按标签偏移量计算版本、Java 8 工具链、日志依赖和 ForgeGradle `[6.0.36,6.2)` 引用。
- [F4] 本地基线提交 `307dd3f0e6e56f336ec910b1a0a5690f90031366`：`gradle.properties`、`build.gradle`、`gradle/wrapper/gradle-wrapper.properties`、`src/main/resources/META-INF/mods.toml` 和 `src/main/java/live/noumifuurinn/`。可在 exporter 仓库中使用 `git show 307dd3f0e6e56f336ec910b1a0a5690f90031366:<path>` 查看原始文件；并行修改已改变工作树结构。
- [F5] 官方 Forge 文档源码：[1.16.x 入门与映射策略](https://github.com/MinecraftForge/Documentation/blob/c63fe4fe4164b521926377726815c8ca8dc0cf63/docs/gettingstarted/index.md)；[当前官方 1.16.x MDK 构建](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/mdk/build.gradle)。
- [F6] 官方 Java 源码：[1.16 tick](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/event/TickEvent.java)、[1.18 tick](https://github.com/MinecraftForge/MinecraftForge/blob/1.18.x/src/main/java/net/minecraftforge/event/TickEvent.java)、[1.19.2 tick](https://github.com/MinecraftForge/MinecraftForge/blob/1.19.2/src/main/java/net/minecraftforge/event/TickEvent.java)；[1.16 玩家](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/event/entity/player/PlayerEvent.java)、[1.18 玩家](https://github.com/MinecraftForge/MinecraftForge/blob/1.18.x/src/main/java/net/minecraftforge/event/entity/player/PlayerEvent.java)、[1.19.2 玩家](https://github.com/MinecraftForge/MinecraftForge/blob/1.19.2/src/main/java/net/minecraftforge/event/entity/player/PlayerEvent.java)；[旧版生命周期基类](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/fml/event/server/ServerLifecycleEvent.java)、[旧版开始停机事件](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/fml/event/server/FMLServerStoppingEvent.java)、[1.18 启动完成事件](https://github.com/MinecraftForge/MinecraftForge/blob/1.18.x/src/main/java/net/minecraftforge/event/server/ServerStartedEvent.java)；FML 构造流程：[1.16](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/fml/javafmlmod/FMLModContainer.java)、[1.18](https://github.com/MinecraftForge/MinecraftForge/blob/1.18.x/javafmllanguage/src/main/java/net/minecraftforge/fml/javafmlmod/FMLModContainer.java)、[43.5](https://github.com/MinecraftForge/MinecraftForge/blob/43.5/javafmllanguage/src/main/java/net/minecraftforge/fml/javafmlmod/FMLModContainer.java)、[47.4](https://github.com/MinecraftForge/MinecraftForge/blob/47.4/javafmllanguage/src/main/java/net/minecraftforge/fml/javafmlmod/FMLModContainer.java)。
- [F7] 官方[旧版 ExtensionPoint 仅服务端示例](https://github.com/MinecraftForge/MinecraftForge/blob/1.16.x/src/main/java/net/minecraftforge/fml/ExtensionPoint.java)。
- [F8] 官方 [1.16.5 工具链现代化提交](https://github.com/MinecraftForge/MinecraftForge/commit/ed3ac8a1228adbf6e0d6458b91769c307c805ccc)，明确保留 MCP 类名，同时应用官方方法/字段名。

### NeoForge

- [N1] [官方 Maven 元数据](https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml)，已获取并按 XML 解析。
- [N2] 确切发布方归档：[20.4.251 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.4.251/neoforge-20.4.251-userdev.jar)、[20.4.251 源码](https://maven.neoforged.net/releases/net/neoforged/neoforge/20.4.251/neoforge-20.4.251-sources.jar)；[21.1.249 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-userdev.jar)、[21.1.249 源码](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.249/neoforge-21.1.249-sources.jar)；[21.8.54 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.8.54/neoforge-21.8.54-userdev.jar)、[21.8.54 源码](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.8.54/neoforge-21.8.54-sources.jar)；[21.11.45 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.11.45/neoforge-21.11.45-userdev.jar)、[21.11.45 源码](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.11.45/neoforge-21.11.45-sources.jar)；[26.1.2.103 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.1.2.103/neoforge-26.1.2.103-userdev.jar)、[26.2.0.76 userdev](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.2.0.76/neoforge-26.2.0.76-userdev.jar)、[26.2.0.76 源码](https://maven.neoforged.net/releases/net/neoforged/neoforge/26.2.0.76/neoforge-26.2.0.76-sources.jar)。已检查条目包括 `config.json`、`event/TickEvent.java` 或 `event/tick/ServerTickEvent.java`、`event/entity/player/PlayerEvent.java`、`event/server/Server*Event.java`、`event/EventHooks.java` 和 `server/ServerLifecycleHooks.java`。
- [N3] 官方归档 1.20.4 MDK：[属性](https://github.com/neoforged/MDK/blob/archive/1.20.4/gradle.properties)、[元数据](https://github.com/neoforged/MDK/blob/archive/1.20.4/src/main/resources/META-INF/mods.toml)、[入口点](https://github.com/neoforged/MDK/blob/archive/1.20.4/src/main/java/com/example/examplemod/ExampleMod.java)；[FML 2.0.17 源码](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/2.0.17/loader-2.0.17-sources.jar)，重点包括 `FMLModContainer`、`ModLoadingContext`、`ModContainer`、`ModConfigEvent`、`ModInfo` 和 `ModFileParser`。
- [N4] 官方 [1.21.1 模组文件文档源码](https://github.com/neoforged/Documentation/blob/816c03d31ff7948179c7bd4a58d23bcfda09c18a/versioned_docs/version-1.21.1/gettingstarted/modfiles.md)、[事件总线文档](https://github.com/neoforged/Documentation/blob/816c03d31ff7948179c7bd4a58d23bcfda09c18a/versioned_docs/version-1.21.1/concepts/events.md)、[1.21.1 MDK 属性](https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle/blob/main/gradle.properties)、[1.21.1 模板](https://github.com/NeoForgeMDKs/MDK-1.21.1-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)、[1.21.8 模板](https://github.com/NeoForgeMDKs/MDK-1.21.8-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)、[1.21.11 模板](https://github.com/NeoForgeMDKs/MDK-1.21.11-ModDevGradle/blob/main/src/main/templates/META-INF/neoforge.mods.toml)。
- [N5] 确切 FML 源码：[4.0.44](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/4.0.44/loader-4.0.44-sources.jar)、[10.0.36](https://maven.neoforged.net/releases/net/neoforged/fancymodloader/loader/10.0.36/loader-10.0.36-sources.jar)。已检查 `FMLModContainer`、`ModContainer`、`ModConfigEvent`、`BuiltInLanguageLoader`、`LanguageProviderLoader` 和 `VersionSupportMatrix`。

### 构建工具与 Java

- [G1] [Gradle 官方版本 API](https://services.gradle.org/versions/all)；[ForgeGradle 6 环境检查](https://github.com/MinecraftForge/ForgeGradle/blob/0aaf725ec147c16243ad1985514474d9fa576b24/src/common/java/net/minecraftforge/gradle/common/util/EnvironmentChecks.java)。
- [G2] 官方 Gradle Java 兼容性文档源码：[8.14.3](https://github.com/gradle/gradle/blob/v8.14.3/platforms/documentation/docs/src/docs/userguide/releases/compatibility.adoc) 和 [9.1.0](https://github.com/gradle/gradle/blob/v9.1.0/platforms/documentation/docs/src/docs/userguide/releases/compatibility.adoc)。Java 25 在工具链和运行 Gradle 两方面的支持均明确始于 9.1.0。
- [G3] MDG [官方 README](https://github.com/neoforged/ModDevGradle/blob/main/README.md)、[旧版范围/重混淆](https://github.com/neoforged/ModDevGradle/blob/main/LEGACY.md)、[破坏性变更](https://github.com/neoforged/ModDevGradle/blob/main/BREAKING_CHANGES.md)、[已合并的 1.20.4 修复 #212](https://github.com/neoforged/ModDevGradle/pull/212)；确切 **2.0.146** 版本的[已发布变更日志](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146-changelog.txt)、[源码](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146-sources.jar)、[二进制](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146.jar)、[模块](https://maven.neoforged.net/releases/net/neoforged/moddev-gradle/2.0.146/moddev-gradle-2.0.146.module)、[插件标记元数据](https://maven.neoforged.net/releases/net/neoforged/moddev/net.neoforged.moddev.gradle.plugin/maven-metadata.xml)。已在发布二进制常量池中检查引导代码的 Java/Gradle 检查；未执行任何插件。
- [G4] [官方 MDG Java/Gradle 引导源码](https://github.com/neoforged/ModDevGradle/blob/main/src/java8/java/net/neoforged/moddevgradle/boot/TrampolinePlugin.java)。不要根据发布模块的引导属性 `org.gradle.jvm.version=8` 推断守护进程兼容 Java 8。
- [G5] NeoGradle [归档 1.20.4 MDK 构建](https://github.com/neoforged/MDK/blob/archive/1.20.4/build.gradle)、[MDK wrapper](https://github.com/neoforged/MDK/blob/archive/1.20.4/gradle/wrapper/gradle-wrapper.properties)、[7.0.192 模块约束](https://maven.neoforged.net/releases/net/neoforged/gradle/userdev/7.0.192/userdev-7.0.192.module)、[官方 README](https://github.com/neoforged/NeoGradle/blob/NG_7.0/README.md)、[已发布版本](https://maven.neoforged.net/releases/net/neoforged/gradle/userdev/maven-metadata.xml)。
- [G6] [Shadow 8.3.6 官方 README 与兼容性表](https://github.com/GradleUp/shadow/blob/8.3.6/README.md)。
- [J1] [Mojang 发行清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json)；确切版本清单及其 `javaVersion.majorVersion`：[1.16.5](https://piston-meta.mojang.com/v1/packages/fba9f7833e858a1257d810d21a3a9e3c967f9077/1.16.5.json)、[1.18.2](https://piston-meta.mojang.com/v1/packages/334b33fcba3c9be4b7514624c965256535bd7eba/1.18.2.json)、[1.19.2](https://piston-meta.mojang.com/v1/packages/ed548106acf3ac7e8205a6ee8fd2710facfa164f/1.19.2.json)、[1.20.1](https://piston-meta.mojang.com/v1/packages/19f5ae58f9c31bd3b0923cb822e99e3162bd62ab/1.20.1.json)、[1.20.4](https://piston-meta.mojang.com/v1/packages/d46f9fa64283a9fca9b8e9a53e785f2ad15793fa/1.20.4.json)、[1.21.1](https://piston-meta.mojang.com/v1/packages/ca98b8ed4ba12c176a1e75cb5a5555a90cfe0b6c/1.21.1.json)、[1.21.8](https://piston-meta.mojang.com/v1/packages/b85dbecef06779de453ae356096e771f1094b1c1/1.21.8.json)、[1.21.11](https://piston-meta.mojang.com/v1/packages/a8fbc2763ec360d88eb92a791db7a6f79cdda346/1.21.11.json)。
- [J2] Mojang [26.1.2 清单](https://piston-meta.mojang.com/v1/packages/0936ffb5a6dd44735578d5785fa4b0022a2df64c/26.1.2.json)、[26.2 清单](https://piston-meta.mojang.com/v1/packages/3592ebc61c6b6c33bb8228fe5a9e90221df0be68/26.2.json)；官方 [26.2 MDK 构建](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/build.gradle)和 [wrapper](https://github.com/NeoForgeMDKs/MDK-26.2-ModDevGradle/blob/main/gradle/wrapper/gradle-wrapper.properties)；当前 [NeoForge Java 25 前置要求](https://github.com/neoforged/Documentation/blob/816c03d31ff7948179c7bd4a58d23bcfda09c18a/docs/gettingstarted/index.md)。
- [J3] 实际检查过的 Mojang 发布方服务端映射：[1.16.5](https://piston-data.mojang.com/v1/objects/41285beda6d251d190f2bf33beadd4fee187df7a/server.txt)、[1.18.2](https://piston-data.mojang.com/v1/objects/e562f588fea155d96291267465dc3323bfe1551b/server.txt)、[1.20.4](https://piston-data.mojang.com/v1/objects/c1cafe916dd8b58ed1fe0564fc8f786885224e62/server.txt)、[1.21.1](https://piston-data.mojang.com/v1/objects/03f8985492bda0afc0898465341eb0acef35f570/server.txt)、[1.21.8](https://piston-data.mojang.com/v1/objects/eb1e1eb47cb740012fc82eacc394859463684132/server.txt)、[1.21.11](https://piston-data.mojang.com/v1/objects/5621e9253f05fd57872bbe7f8ddf5f9a7d525955/server.txt)。相关类章节：`MinecraftServer`、`ServerLevel`、`ServerChunkCache`、`PlayerList`、`Entity`、`Player`、`ResourceKey` 和 `LevelStorageSource$LevelStorageAccess`。

### 依赖

- [D1] Micrometer [v1.15.1 官方 Java 基线](https://github.com/micrometer-metrics/micrometer/blob/v1.15.1/README.md)；发布方 Maven [核心 JAR](https://repo.maven.apache.org/maven2/io/micrometer/micrometer-core/1.15.1/micrometer-core-1.15.1.jar)、[注册表 JAR](https://repo.maven.apache.org/maven2/io/micrometer/micrometer-registry-prometheus/1.15.1/micrometer-registry-prometheus-1.15.1.jar)、[注册表 POM](https://repo.maven.apache.org/maven2/io/micrometer/micrometer-registry-prometheus/1.15.1/micrometer-registry-prometheus-1.15.1.pom)。
- [D2] Jetty [12.0.23 官方 POM](https://github.com/jetty/jetty.project/blob/jetty-12.0.23/pom.xml)、[发布方服务端 JAR](https://repo.maven.apache.org/maven2/org/eclipse/jetty/jetty-server/12.0.23/jetty-server-12.0.23.jar)。
- [D3] JDK 文档：[UnixDomainSocketAddress](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/net/UnixDomainSocketAddress.html)、[Stream.toList](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/stream/Stream.html#toList())、[List.of](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/List.html#of())、[Path.of](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/file/Path.html#of(java.lang.String,java.lang.String...))、[Java 8 HttpServer](https://docs.oracle.com/javase/8/docs/jre/api/net/httpserver/spec/com/sun/net/httpserver/HttpServer.html)。五个 API 页面均已获取；其 `Since` 条目确认 Unix 域地址和 `Stream.toList` 自 Java 16 引入，`List.of` 自 Java 9 引入，`Path.of` 自 Java 11 引入，`HttpServer` 自 Java 6 引入。
- [D4] Prometheus 发布方 Maven [1.3.8 核心 JAR](https://repo.maven.apache.org/maven2/io/prometheus/prometheus-metrics-core/1.3.8/prometheus-metrics-core-1.3.8.jar)、[核心 POM](https://repo.maven.apache.org/maven2/io/prometheus/prometheus-metrics-core/1.3.8/prometheus-metrics-core-1.3.8.pom)。
