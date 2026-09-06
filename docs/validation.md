# 验证

本文保留 `2.3.0` 首批实现与中文注释变更的历史记录。`2.4.0` 扩展至 33 个目标后的构建、运行和修复结果见 [版本扩展验证](version-expansion-validation.md)，不要把下述旧运行结果或旧哈希作为新产物的证明。

验证日期：2026-09-05 UTC。模组版本：`2.3.0`。

## 中文注释与文档变更

本轮补充了源码、测试、构建和冒烟脚本的中文注释，并翻译全部现有 Markdown 文档。通过修改前后的 Java、JavaScript 语法结构比较确认运行逻辑不变；配置键、默认值、指标名和接口保持不变。仅配置中的两处说明文字、Gradle 任务说明及 CI 展示名称进行了中文化。

本轮重新验证了核心的 Java 8 测试、全部 40 项自动化测试，以及八个目标的源码模板生成、Java 编译和资源处理。原有文档链接、历史哈希和可执行示例均已核对保留。

本轮没有重新打包可安装模组 JAR，也没有重新执行安装后服务器冒烟测试。下方完整构建与运行验证记录属于多版本功能实现阶段；历史哈希不能用于宣称此后重新打包的 JAR 已再次通过装服测试。

## 构建矩阵

以下全部八个目标均已完成 `build`，包括最终依赖打包 JAR 的 `verifyArchive` 任务。Forge 目标还完成了 `reobfShadowJar`。

| 目标 | 加载器固定版本 | Java 字节码上限 | 构建 / 归档检查 |
| --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 | 通过 |
| forge-1.18.2 | 40.3.12 | 17 | 通过 |
| forge-1.19.2 | 43.5.2 | 17 | 通过 |
| forge-1.20.1 | 47.4.23 | 17 | 通过 |
| neoforge-1.20.4 | 20.4.251 | 17 | 通过 |
| neoforge-1.21.1 | 21.1.249 | 21 | 通过 |
| neoforge-1.21.8 | 21.8.54 | 21 | 通过 |
| neoforge-1.21.11 | 21.11.45 | 21 | 通过 |

环境：Linux x86_64、Gradle wrapper 8.13、运行于 JDK 21 的 Gradle 守护进程，以及已安装的 Java 8 / 17 / 21 工具链。NeoForge 1.21.x 构建使用了 `CI=true`，选择 ModDevGradle 的二进制转换流水线。未单独验证完整反编译和 IDE 运行配置。

归档检查会检查必需的适配器/核心/Prometheus 类、现代 Jetty 依赖、加载器专用元数据、未展开的占位符、意外打包的 Minecraft/加载器内容、内嵌库的包名重定位，以及每个基础类的字节码主版本。多版本 JAR 条目不纳入基础字节码检查。这是打包检查，并不能证明服务器能够加载该产物。

```sh
bash gradlew -Ptarget=forge-1.16.5 build --max-workers=2
CI=true bash gradlew -Ptarget=neoforge-1.21.11 build --max-workers=2
```

对 `gradle/targets.json` 中的每个键重复执行，即可复现完整矩阵。仓库中的 CI 工作流会自动执行这些操作。

## 核心与传输测试

- 核心：23 个 JUnit 测试在 Java 8 和 Java 17 上通过。
- 共享服务端适配器：3 个测试在 Java 17 上通过，覆盖绑定失败恢复、无效配置重载恢复，以及事件驱动的短时玩家会话。这些测试使用小型游戏/传输测试替身编译真实的 `ServerMonitor`。
- Jetty 传输实现：14 个 JUnit 测试在 Java 17 上通过，包含实际的 Unix 域 HTTP 请求、gzip、TCP/Unix 清理、重启，以及文件/套接字所有权冲突。
- 集成所有模块后，重新执行的 `-Ptarget=core -PcoreTestJavaVersion=8 build --rerun-tasks` 通过，其中核心运行于 Java 8，Jetty 运行于 Java 17。
- 核心测试会检查完整的已解析运行时依赖图是否具有兼容 Java 8 的基础字节码，而不只检查 exporter 类。
- `git diff --check` 通过。

核心覆盖范围包括现有指标名称和单位、标签及转义、每个指标开关、不可变快照、世界移除、玩家改名及五分钟离线保留、tick/TPS 窗口、关闭/重启、启动失败、并发抓取/更新、HTTP 路由、端口释放、不泄漏时间序列的 GC 计时器预加载、直接玩家事件，以及缓慢/不完整 HTTP 请求头的超时处理。核心、适配器和 Jetty 模块合计 40 个测试。

## 运行时范围

已安装独立服务器的测试结果、精确产物哈希及复现命令单独记录在 `runtime-smoke.md` 中。只有该文档中明确通过的目标才经过运行时冒烟验证；仅构建成功不能作出这一声明。

自动化冒烟测试之外仍需验证：

- 真实客户端加入/退出/重新加入，以及客户端可不安装模组的行为。
- 有代表性的大型整合包及动态创建的维度。
- 客户端 JVM 中集成服务器的生命周期。
- Windows/macOS 作为宿主的情况，以及 Windows 上的 Unix 套接字回退。
- 新版 Minecraft 的自定义 tick 速率、freeze、step 和 sprint 行为。
- 中间 Minecraft 发行版，以及低于已固定且经过测试的最低版本的旧加载器版本。

不包含 Minecraft 26.x。它要求 Java 25，需要独立的 Gradle 9 构建运行环境，而 ForgeGradle 6 要求 Gradle 8。

## 研究与实施

`multiversion-research.md` 保留了初始研究及其不确定性。后续实施已解析 Forge 坐标并构建矩阵中的每一项；实际插件/加载器固定版本记录在 `platform/build.gradle` 和 `gradle/targets.json` 中。具体而言，实际运行环境仍为 Gradle 8.13，ForgeGradle 为 6.0.54，而 NeoForge 1.20.4 使用 NeoGradle 7.0.192。这些组合已在此环境中实际构建，并非仅根据文档推断。
