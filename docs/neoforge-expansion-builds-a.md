# NeoForge 扩展构建验证 A 组

> 中间构建记录：本文不证明服务端运行通过。最终装服结果与已知问题见 [整体扩展验证](version-expansion-validation.md)，不要用本页构建成功替代运行验证。

## 范围与结论

2026-09-05 在当前工作区验证版本 `2.4.0`。本组七个目标全部构建成功，均在本次 `build` 中实际执行 `:platform:verifyArchive`，并输出 `Verified installable archive`。成功 7，失败 0，未做 0，重试 0。

仅新增本文档；没有修改生产源码、共享核心、目标矩阵、构建配置或其他文档。没有启动服务器，没有提交或 push，没有删除、伪造共享缓存。工作区包含父会话及其他组的并行变更，本报告不把这些变更归为本组工作。未验证 1.20.4，它不属于本组。

本次是允许使用已有真实缓存的增量构建，不是清空缓存后的重建，也不代表运行时兼容性验证。

## 执行方式

工作目录为 `/root/dev/mc`，各目标使用以下命令，单条命令 timeout 为 600 秒：

```bash
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  JAVA_HOME_25_X64=/tmp/forge-exporter-jdks/jdk-25 \
  node forge-exporter/tools/build.mjs -Ptarget=<target> build --max-workers=2 \
  > /tmp/forge-exporter-expansion-builds/<target>.log 2>&1
```

构建按以下批次执行，仅通过 `multi_tool_use.parallel` 并发，最多两个构建同时运行；前一批完成并检查结果后再进入下一批：

1. `neoforge-1.20.2`、`neoforge-1.20.3`
2. `neoforge-1.20.6`、`neoforge-1.21`
3. `neoforge-1.21.1`、`neoforge-1.21.2`
4. `neoforge-1.21.3`

统一入口使用 JDK 21 运行 Gradle 8.13，游戏编译工具链见下表。所有构建命令退出码均为 0。首次查找目录说明文件的辅助 `find` 命令曾超时，构建命令均未超时；之后已按明确的祖先目录检查，没有发现适用的 `AGENTS.md`。

## 构建结果

日志均位于 `/tmp/forge-exporter-expansion-builds/`；表中的行号对应本次日志。成功记录同时包含 `:platform:verifyArchive` 和下一行最终产物验证消息。

| 目标 | 构建插件 | 完整 NeoForge pin | 游戏 JDK | 结果 | Gradle 耗时 | 日志 | verifyArchive 行 | BUILD SUCCESSFUL 行 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | NeoGradle | 20.2.93 | 17 | 成功 | 2m 39s | neoforge-1.20.2.log | 56 | 83 |
| neoforge-1.20.3 | NeoGradle | 20.3.8-beta | 17 | 成功 | 2m 27s | neoforge-1.20.3.log | 66 | 93 |
| neoforge-1.20.6 | ModDev | 20.6.141 | 21 | 成功 | 1m 45s | neoforge-1.20.6.log | 77 | 104 |
| neoforge-1.21 | ModDev | 21.0.167 | 21 | 成功 | 1m 27s | neoforge-1.21.log | 77 | 104 |
| neoforge-1.21.1 | ModDev | 21.1.249 | 21 | 成功 | 13s | neoforge-1.21.1.log | 70 | 97 |
| neoforge-1.21.2 | ModDev | 21.2.1-beta | 21 | 成功 | 1m 4s | neoforge-1.21.2.log | 81 | 108 |
| neoforge-1.21.3 | ModDev | 21.3.97 | 21 | 成功 | 54s | neoforge-1.21.3.log | 79 | 106 |

`verifyArchive` 检查最终可安装 JAR，覆盖入口和核心类、重定位依赖、目标 Java 字节码上限、metadata 展开和版本、错误世代 metadata 排除，以及游戏/加载器类不得混入等。未出现生产源码编译错误、原版补丁错误或确定性工具链错误；未触发临时下载重试。

## 最终产物 SHA-256

以下均是构建成功后读取最终可安装 JAR 字节计算的 SHA-256，不是薄 JAR，也不是旧版 2.3.0 产物。路径相对于仓库 `/root/dev/mc/forge-exporter`。

| 最终产物 | SHA-256 |
| --- | --- |
| `build/neoforge-1.20.2/libs/forgeexporter-2.4.0-neoforge-1.20.2.jar` | `4cfdc683e4d703293cd59298a4589bd87ff61d5f703f3ba56e5e2c1da53b33f4` |
| `build/neoforge-1.20.3/libs/forgeexporter-2.4.0-neoforge-1.20.3.jar` | `a7530efcb978c2b95dd8c6adf26d2d5419edb88d0b0d149046194852d80315b2` |
| `build/neoforge-1.20.6/libs/forgeexporter-2.4.0-neoforge-1.20.6.jar` | `eec8203801bafcb6f1dbdbaaa87e7f10a9e07d53ea60b62a533470d9b71cf1df` |
| `build/neoforge-1.21/libs/forgeexporter-2.4.0-neoforge-1.21.jar` | `48d35fcf68c8a4a4537b2b849b561d7b32c9b6ed8f9377cac6befa31a58e7df1` |
| `build/neoforge-1.21.1/libs/forgeexporter-2.4.0-neoforge-1.21.1.jar` | `041312fe045c57ff11a0b6b33a89941176ccf5767fd1c7db23b20994b5947bf4` |
| `build/neoforge-1.21.2/libs/forgeexporter-2.4.0-neoforge-1.21.2.jar` | `592f9eab75d29781f12a823c8c2eed4cbc9077da6952f600fe22fb7f48383afb` |
| `build/neoforge-1.21.3/libs/forgeexporter-2.4.0-neoforge-1.21.3.jar` | `ec57318c9518d050ea3e322a47a9d1f1400a3724cda2f84dd81babfdd269bdde` |

## 包内 Metadata

以下字段直接从上述最终 JAR 内解压读取，而非仅从模板推断。所有目标共同声明：`modLoader = "javafml"`、`modId = "forgeexporter"`、模组 `version = "2.4.0"`、`license = "MIT"`；两项依赖均为 `ordering = "NONE"`、`side = "BOTH"`。所有 manifest 均为 `Manifest-Version: 1.0`、`Implementation-Version: 2.4.0`、`FMLModType: MOD`。

| 目标 | 包内 metadata 路径 | 顶层 FML loaderVersion | NeoForge versionRange | Minecraft versionRange | 两项依赖声明 |
| --- | --- | --- | --- | --- | --- |
| neoforge-1.20.2 | META-INF/mods.toml | `[1,)` | `[20.2.93,)` | `[1.20.2]` | `mandatory = true` |
| neoforge-1.20.3 | META-INF/mods.toml | `[1,)` | `[20.3.8-beta,)` | `[1.20.3]` | `mandatory = true` |
| neoforge-1.20.6 | META-INF/neoforge.mods.toml | `[3,)` | `[20.6.141,)` | `[1.20.6]` | `type = "required"` |
| neoforge-1.21 | META-INF/neoforge.mods.toml | `[4,)` | `[21.0.167,)` | `[1.21]` | `type = "required"` |
| neoforge-1.21.1 | META-INF/neoforge.mods.toml | `[4,)` | `[21.1.249,)` | `[1.21.1]` | `type = "required"` |
| neoforge-1.21.2 | META-INF/neoforge.mods.toml | `[4,)` | `[21.2.1-beta,)` | `[1.21.2]` | `type = "required"` |
| neoforge-1.21.3 | META-INF/neoforge.mods.toml | `[5,)` | `[21.3.97,)` | `[1.21.3]` | `type = "required"` |

1.20.2/1.20.3 另含 `displayTest = "IGNORE_SERVER_VERSION"`。两个 Beta pin 的 `-beta` 后缀在配置日志及包内依赖区间中均完整保留；产物文件名按现有构建规则命名，不含加载器 pin，本组未改名。

## 收尾与未覆盖范围

所有本组构建调用均已返回；收尾进程检查未发现残留的构建入口、Gradle Wrapper、Gradle Daemon、NeoForm 或超时的目录查找进程。没有停止共享服务或清理其他组资源。

未做服务器启动、运行时 smoke、客户端连接验证、冷缓存复现及 1.20.4 构建；这些不属于本组要求。七个指定目标没有遗漏项。
