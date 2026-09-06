# NeoForge 扩展构建验证组 B

> 中间构建记录：本文不证明服务端运行通过。最终装服结果与已知问题见 [整体扩展验证](version-expansion-validation.md)，不要用本页构建成功替代运行验证。

## 结论与边界

验证日期：2026-09-05（UTC+08:00）。Forge Exporter 版本：`2.4.0`。

本组依次启动所列 11 个目标，最终全部完成完整 `build`，退出码均为 0；每个目标的日志都有实际执行的 `:platform:verifyArchive` 和 `Verified installable archive`，不是仅编译通过或沿用旧 JAR 的判断。10 个目标首轮成功，`neoforge-26.1` 首轮下载失败，在不改代码、不操作缓存的情况下原命令重试一次成功。

**构建验证不等于运行验证。** 本组没有启动 Minecraft 服务器，没有验证加载器实际加载、生命周期事件、指标 HTTP 端点、命令或游戏内行为。`neoforge-26.2` 按任务边界未重复构建，不能计入本组实测数量。

本会话仅新增本文档，没有修改源码、目标矩阵、构建配置或其他文档，没有删除或伪造缓存，没有提交或 push。父会话及其他组的既有、并行修改保持原样。正常构建产生的目标产物和工具自动下载的缓存不属于手工修改。

## 执行环境

全部目标使用 ModDevGradle `2.0.146`。1.21 系列使用 Gradle `8.13`、目标 JDK 21；26.1 系列使用 Gradle `9.2.1`、目标 JDK 25。统一入口由 JDK 21 启动 Gradle，游戏编译工具链单独选择。

工作目录为 `/root/dev/mc`，各目标执行以下命令，将 `<target>` 替换为表中完整目标 ID：

```sh
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs -Ptarget=<target> build --max-workers=2 \
  > /tmp/forge-exporter-expansion-builds/<target>.log 2>&1
```

每条命令 timeout 为 600 秒，本会话最多两个构建并发，并发只通过 `multi_tool_use.parallel` 执行。前四批依次为 1.21.4/1.21.5、1.21.6/1.21.7、1.21.8/1.21.9、1.21.10/1.21.11；第五批为 26.1/26.1.1，待二者结束后，第六批执行 26.1 的唯一重试及 26.1.2。

## 构建日志

日志根目录：`/tmp/forge-exporter-expansion-builds/`。下表行号分别指向 `Verified installable archive` 与 `BUILD SUCCESSFUL`，耗时为最终成功轮的 Gradle 输出。

| 目标 | NeoForge 完整 pin | 结果 | 耗时 | 日志文件 | 验证/成功行 |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.21.4 | 21.4.157 | 首轮成功 | 1m 15s | `neoforge-1.21.4.log` | 84 / 110 |
| neoforge-1.21.5 | 21.5.98 | 首轮成功 | 1m 6s | `neoforge-1.21.5.log` | 84 / 110 |
| neoforge-1.21.6 | 21.6.20-beta | 首轮成功 | 1m 35s | `neoforge-1.21.6.log` | 84 / 110 |
| neoforge-1.21.7 | 21.7.25-beta | 首轮成功 | 1m 33s | `neoforge-1.21.7.log` | 85 / 111 |
| neoforge-1.21.8 | 21.8.54 | 首轮成功 | 23s | `neoforge-1.21.8.log` | 71 / 97 |
| neoforge-1.21.9 | 21.9.16-beta | 首轮成功 | 32s | `neoforge-1.21.9.log` | 74 / 100 |
| neoforge-1.21.10 | 21.10.64 | 首轮成功 | 55s | `neoforge-1.21.10.log` | 84 / 110 |
| neoforge-1.21.11 | 21.11.45 | 首轮成功 | 12s | `neoforge-1.21.11.log` | 71 / 97 |
| neoforge-26.1 | 26.1.0.19-beta | 下载失败后重试成功 | 36s | `neoforge-26.1.log` | 69 / 95 |
| neoforge-26.1.1 | 26.1.1.15-beta | 首轮成功 | 1m 22s | `neoforge-26.1.1.log` | 70 / 96 |
| neoforge-26.1.2 | 26.1.2.103 | 首轮成功 | 1m 1s | `neoforge-26.1.2.log` | 68 / 94 |

`verifyArchive` 检查最终可安装 JAR 的入口、核心、Prometheus 和 Jetty 必需类、元数据文件及版本、占位符展开、依赖重定位、禁止夹带游戏或加载器类，以及基础 class 的 Java 版本上限。此次没有添加或修改验证逻辑。部分共享模块及已有 Minecraft 中间产物复用了正常 Gradle/NeoForm 缓存，不声称是清空缓存后的全新构建；平台测试为 `NO-SOURCE`，不能把 `build` 成功解释为新增了平台行为测试。

## 最终产物 SHA-256

以下哈希直接读取最终可安装 JAR 计算，不是薄 JAR，也不是依赖缓存哈希。仓库根目录为 `/root/dev/mc/forge-exporter`，每行产物路径固定为：

```text
build/<target>/libs/forgeexporter-2.4.0-<target>.jar
```

| 目标 | SHA-256 |
| --- | --- |
| neoforge-1.21.4 | `c5582f5c96c351572749b14ebb2598e80ef24277f10a99ce584335b5ffef8688` |
| neoforge-1.21.5 | `6725a51fb057d701a9ba3e32746620584b9980bb182936614a75906d4340f855` |
| neoforge-1.21.6 | `7fc44ab66c34d8add98e705266988a147d480931a7ab9e00f4dbfbf330c2c05a` |
| neoforge-1.21.7 | `b2cd1e5a3e4fcc99b563b4db26d9e12d954c04def0d464165517e03d671bbc15` |
| neoforge-1.21.8 | `ec0c64049eb4fedc30ee831577f530fe413f9187c3d5d8ff10553681d5205aac` |
| neoforge-1.21.9 | `a16b2185648c86de0c1b0ec37cba61eac0eb1c05e66450e71c8a68794464076b` |
| neoforge-1.21.10 | `30ffbf6d6688691b9fa1d8b204f9d81e71cbebc8ef73ab0e8c99b0808bb3943b` |
| neoforge-1.21.11 | `e9c60726050793743b3c743ece52849a7a9aa8c840d6b4a869bb7766b9fa3694` |
| neoforge-26.1 | `ba95a3563850ee9fc41bad081f8ddba026dd09e5fd79b064d6c1e85d13a8e307` |
| neoforge-26.1.1 | `3343a96df7845071c2548930448cfc76601a7f4021868c48a5ce1509f008a61b` |
| neoforge-26.1.2 | `bf45e3af0c8d4386ebf05af8e6ef2b975400b373858dd6e59e933179a5d6f29a` |

## 最终 JAR Metadata

逐个用 `unzip -p` 从上述 JAR 提取 `META-INF/neoforge.mods.toml`，通过 Python 标准库 `tomllib` 解析，而不是以源码模板推断归档内容。已自动比较模组版本、NeoForge 完整依赖区间、Minecraft 精确区间及 modern 模板顶层字段缺省状态。

全部归档的共同字段如下：

- 顶层 `license = "MIT"`。
- `[[mods]]` 中 `modId = "forgeexporter"`、`version = "2.4.0"`、`displayName = "Forge Exporter"`、`description = "Server-side Minecraft metrics for Prometheus."`。
- 两个 `[[dependencies.forgeexporter]]` 的 `modId` 分别为 `neoforge` 和 `minecraft`，均为 `type = "required"`、`ordering = "NONE"`、`side = "BOTH"`。

| 目标 | 顶层 modLoader | 顶层 loaderVersion | NeoForge versionRange | Minecraft versionRange |
| --- | --- | --- | --- | --- |
| neoforge-1.21.4 | `javafml` | `[6,)` | `[21.4.157,)` | `[1.21.4]` |
| neoforge-1.21.5 | `javafml` | `[7,)` | `[21.5.98,)` | `[1.21.5]` |
| neoforge-1.21.6 | 不声明 | 不声明 | `[21.6.20-beta,)` | `[1.21.6]` |
| neoforge-1.21.7 | 不声明 | 不声明 | `[21.7.25-beta,)` | `[1.21.7]` |
| neoforge-1.21.8 | 不声明 | 不声明 | `[21.8.54,)` | `[1.21.8]` |
| neoforge-1.21.9 | 不声明 | 不声明 | `[21.9.16-beta,)` | `[1.21.9]` |
| neoforge-1.21.10 | 不声明 | 不声明 | `[21.10.64,)` | `[1.21.10]` |
| neoforge-1.21.11 | 不声明 | 不声明 | `[21.11.45,)` | `[1.21.11]` |
| neoforge-26.1 | 不声明 | 不声明 | `[26.1.0.19-beta,)` | `[26.1]` |
| neoforge-26.1.1 | 不声明 | 不声明 | `[26.1.1.15-beta,)` | `[26.1.1]` |
| neoforge-26.1.2 | 不声明 | 不声明 | `[26.1.2.103,)` | `[26.1.2]` |

1.21.6 起的 FML 9+ 目标使用现有 `neoforge-modern` 资源模板，不声明旧式顶层语言加载器字段。五个 Beta 目标的 `-beta` 后缀在完整 pin 和最终归档依赖下界中均保留，构建通过不改变其 Beta 渠道属性。

## 重试与告警

`neoforge-26.1` 首轮失败证据完整保存在 `/tmp/forge-exporter-expansion-builds/neoforge-26.1.attempt-1.log`：

- 第 21 行：`:platform:createMinecraftArtifacts FAILED`。
- 第 26～33 行：解析 `neoFormRuntimeDependenciesCompileClasspath` 时，下载 `org.lwjgl:lwjgl:3.4.1` 的 `https://libraries.minecraft.net/org/lwjgl/lwjgl/3.4.1/lwjgl-3.4.1.jar` 失败，末级原因为 `Remote host terminated the handshake`，涉及 TLSv1.2/TLSv1.3。
- 第 41 行：`BUILD FAILED in 32s`，首轮退出码为 1，未执行 `verifyArchive`。
- 等待同批 `26.1.1` 成功结束后，保留首轮日志并原命令重试一次；最终日志 `neoforge-26.1.log` 第 69 行验证最终归档、第 95 行 `BUILD SUCCESSFUL in 36s`，退出码为 0。

此次唯一失败是下载握手问题，重试成功，没有发现阻塞构建的确定性代码、工具链或 patch 错误。部分目标日志包含工具未列入 artifact manifest 的警告（ASM 或 binarypatcher），对应工具执行仍成功；还有 `Config.java` 的 deprecated API 提示，以及 Gradle 8/9 对下一个主版本兼容性的弃用提示。这些告警未作为错误隐藏，也不据此宣称未来 Gradle 版本兼容。

全部构建命令均已返回。收尾进程检查未发现本组目标的构建入口、Wrapper、单次 Gradle daemon 或 worker 残留；当时仍在运行的是其他组的 1.20.2/1.20.3 构建及其子进程，未停止或干预。没有启动服务器。
