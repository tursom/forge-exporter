# Forge 扩展构建验证

> 中间记录：本文保留输出目录隔离和 pack 字段修正之前的构建证据。当前产物与运行结论以 [最终 Forge 验证](version-expansion-final-forge.md) 及 [整体扩展验证](version-expansion-validation.md) 为准，旧哈希不能代替新产物验证。

## 范围与结论

验证日期：2026-09-05（本机时区 +08:00）。模组版本：`2.4.0`。

本会话对剩余 9 个 Forge 目标执行完整 `build`，最终全部成功，均有实际执行 `:platform:verifyArchive` 并输出 `Verified installable archive` 的日志。`forge-1.19` 首次完整构建失败，串行复验一次成功，具体故障见下文，不能将其计为首轮成功。

父会话已报告 `forge-1.17.1`、`forge-1.18`、`forge-1.18.1` 构建成功。本会话没有重建这三个目标，只读取其现有 `2.4.0` 产物、计算 SHA256，并核对包格式。父会话报告 1.18 首次 datafixer 下载失败、重试成功；本会话未独立复核该次失败日志。

**构建成功不等于运行验证通过。** 未启动 Minecraft 服务端，未执行服务器 smoke，未验证装服、生命周期、指标端点、真实世界采样或整合包兼容性。运行验证由父会话另行统筹。

本会话只新增本文档，不修改源码、目标矩阵或构建脚本，不提交或 push。工作区有父会话及其他会话的并行修改，本记录描述各命令实际执行时的工作区状态，不代表某个固定提交的干净、无缓存或可复现构建证明。

## 执行方式

工作目录为 `/root/dev/mc`，采用当时已可用的统一入口 `tools/build.mjs`。全部 Forge 目标由它选用标准 Gradle 8.13 Wrapper，使用 JDK 21 运行 Gradle，游戏编译 JDK 由工具链选择。

日志目录预先单独创建：

```bash
mkdir -p /tmp/forge-exporter-expansion-builds
```

每个目标执行以下命令，将 `<target>` 替换为目标名：

```bash
env CI=true \
  JAVA_HOME_8_X64=/usr/lib/jvm/java-8-openjdk \
  JAVA_HOME_16_X64=/tmp/forge-exporter-jdks/jdk-16 \
  JAVA_HOME_17_X64=/usr/lib/jvm/java-17-openjdk \
  JAVA_HOME_21_X64=/usr/lib/jvm/java-21-openjdk \
  node forge-exporter/tools/build.mjs -Ptarget=<target> build --max-workers=2 \
  > /tmp/forge-exporter-expansion-builds/<target>.log 2>&1
```

每条构建命令的工具超时为 600 秒，全部在时限内结束。前两组通过 `multi_tool_use.parallel` 并行执行，每组两个目标：1.16.5 与 1.18.2、1.19 与 1.19.1。遇到共享测试报告写入失败后，本会话改为串行构建；未启动后台构建。其他会话当时有独立的 NeoForge 验证进程，不属于本表结果。

没有手动填充或伪造缓存，没有跳过 archive 检查，没有使用 `-x` 排除任务。正常复用了 Gradle 既有缓存和 `UP-TO-DATE` 结果，未执行 `clean` 或强制重跑全部测试。

## 逐目标结果

日志均位于 `/tmp/forge-exporter-expansion-builds/`。耗时来自 Gradle 日志，不含排队时间。表中“归档通过”指最终重映射的可安装 JAR，而不是薄 JAR。

| 目标 | Forge 版本 | 游戏 JDK | 本会话结果 | 日志 / 耗时 |
| --- | --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 | 首轮成功，归档通过 | `forge-1.16.5.log` / 23s |
| forge-1.17.1 | 37.1.1 | 16 | 父会话报告成功，本会话未重建 | 父会话记录 |
| forge-1.18 | 38.0.17 | 17 | 父会话报告重试成功，本会话未重建 | 父会话记录 |
| forge-1.18.1 | 39.1.2 | 17 | 父会话报告成功，本会话未重建 | 父会话记录 |
| forge-1.18.2 | 40.3.12 | 17 | 首轮成功，归档通过 | `forge-1.18.2.log` / 41s |
| forge-1.19 | 41.1.0 | 17 | 首轮失败，串行复验成功；两轮归档均通过 | `forge-1.19.log` / 2m 10s；`forge-1.19.retry1.log` / 34s |
| forge-1.19.1 | 42.0.9 | 17 | 首轮成功，归档通过 | `forge-1.19.1.log` / 2m 11s |
| forge-1.19.2 | 43.5.2 | 17 | 首轮成功，归档通过 | `forge-1.19.2.log` / 18s |
| forge-1.19.3 | 44.1.23 | 17 | 首轮成功，归档通过 | `forge-1.19.3.log` / 1m 41s |
| forge-1.19.4 | 45.4.5 | 17 | 首轮成功，归档通过 | `forge-1.19.4.log` / 1m 30s |
| forge-1.20 | 46.0.14 | 17 | 首轮成功，归档通过 | `forge-1.20.log` / 1m 11s |
| forge-1.20.1 | 47.4.23 | 17 | 首轮成功，归档通过 | `forge-1.20.1.log` / 17s |

`verifyArchive` 检查包括入口与内置核心类、传输依赖、加载器元数据、包格式矩阵字段、依赖重定位、禁止夹带 Minecraft/加载器类，以及基础 class 的 Java 版本上限。Forge 的最终 JAR 先经过 `reobfShadowJar`。Java 8/16 目标要求 JDK HTTP 且禁止夹带 Jetty，Java 17 目标要求内置 Jetty。

## 实际故障与限制

### Forge 1.19 测试报告写入失败

首轮日志 `forge-1.19.log` 在编译、重映射和归档检查全部完成后，报告：

```text
> Task :transport-jetty:test FAILED
Execution failed for task ':transport-jetty:test'.
> A build operation failed.
  Could not write XML test results for live.noumifuurinn.exporter.JettyMetricsEndpointTest to file /root/dev/mc/forge-exporter/transport-jetty/build/test-results/test/TEST-live.noumifuurinn.exporter.JettyMetricsEndpointTest.xml.
BUILD FAILED in 2m 10s
```

这是测试结果文件写入故障，不是 Java 编译错误，也不是 TLS/Maven 下载失败。同期另一个目标 1.19.1 的 Jetty 测试成功，两个目标使用相同的 `transport-jetty/build` 报告路径，因此怀疑并发写入冲突，但没有通过堆栈或稳定复现确认根因。

本会话没有修改源码、矩阵、脚本或缓存，待该组两个命令都退出后，仅串行复验 1.19 一次。复验完整 `build` 成功且归档检查重新执行，但 `:transport-jetty:test` 为 `UP-TO-DATE`，不能据此声称故障已被修复或测试已重新执行。两轮完整日志分别保留，没有覆盖失败日志。建议后续全矩阵验证串行运行共享模块测试，或由父会话评估输出目录隔离；本文不实施此类修改。

### 测试与警告

- 1.16.5 日志的 `:core:test` 为 `NO-SOURCE`；不能将其描述为核心测试已执行。同期 1.18.2 的核心测试和 Jetty 测试实际执行并成功。
- 1.19.1 的 Jetty 测试实际执行成功；多个后续目标的核心及 Jetty 测试为 `UP-TO-DATE`。所有本次目标的 `:platform:test` 均为 `NO-SOURCE`，不存在据此可宣称通过的游戏运行测试。
- 1.19.2、1.19.4、1.20.1 各有两条 `[removal]` 编译警告，涉及 `ModLoadingContext.get()` 和 `FMLJavaModLoadingContext.get()`，不是构建失败。
- 日志均提示使用了与 Gradle 9 不兼容的弃用特性。这里验证的是 Forge 的 Gradle 8.13 构建，不能外推为 Forge 已支持 Gradle 9。
- 本会话 9 个目标未出现 TLS、Maven 解析或 datafixer 下载故障；父会话 1.18 的历史下载失败只按交接信息记录。

## Minecraft 包格式实证

不是只检查产物是否符合矩阵。本会话逐个读取以下真实 Minecraft 客户端归档中的 `version.json`，解析其 `id` 与 `pack_version`，再与 `gradle/targets.json` 的 `dataPackFormat`、`resourcePackFormat` 及产物 `pack.mcmeta` 中的 `forge:data_pack_format`、`forge:resource_pack_format` 比较：

```text
/root/dev/.gradle/caches/forge_gradle/minecraft_repo/versions/<minecraftVersion>/client.jar
```

读取示例（不解压或改写缓存）：

```bash
unzip -p /root/dev/.gradle/caches/forge_gradle/minecraft_repo/versions/1.19.3/client.jar version.json
unzip -p forge-exporter/build/forge-1.19.3/libs/forgeexporter-2.4.0-forge-1.19.3.jar pack.mcmeta
```

1.16.5 的 `pack_version` 是单个整数 `6`，按该值同时核对 data/resource；其余版本为包含 `data` 与 `resource` 的对象。所有 `version.json.id` 均与目标 Minecraft 版本相同。

| Minecraft | 实际 data | 实际 resource | 矩阵 data/resource | 产物 Forge data/resource | 结果 |
| --- | --- | --- | --- | --- | --- |
| 1.16.5 | 6 | 6 | 6 / 6 | 6 / 6 | 一致 |
| 1.17.1 | 7 | 7 | 7 / 7 | 7 / 7 | 一致 |
| 1.18 | 8 | 8 | 8 / 8 | 8 / 8 | 一致 |
| 1.18.1 | 8 | 8 | 8 / 8 | 8 / 8 | 一致 |
| 1.18.2 | 9 | 8 | 9 / 8 | 9 / 8 | 一致 |
| 1.19 | 10 | 9 | 10 / 9 | 10 / 9 | 一致 |
| 1.19.1 | 10 | 9 | 10 / 9 | 10 / 9 | 一致 |
| 1.19.2 | 10 | 9 | 10 / 9 | 10 / 9 | 一致 |
| 1.19.3 | 10 | 12 | 10 / 12 | 10 / 12 | 一致 |
| 1.19.4 | 12 | 13 | 12 / 13 | 12 / 13 | 一致 |
| 1.20 | 15 | 15 | 15 / 15 | 15 / 15 | 一致 |
| 1.20.1 | 15 | 15 | 15 / 15 | 15 / 15 | 一致 |

本阶段只比较了字段数值，未验证所有版本的字段名是否被加载器实际读取，因此不能据此断言包格式完全匹配。后续复查发现 Forge 1.19.4 起需要枚举式字段名，已修正模板和归档检查并重新构建验证，见最终报告。普通 `pack_format` 等于 data 值，不能将其当作所有版本的资源格式来比较。

## 产物 SHA256

全部从实际最终文件读取字节计算 SHA256。路径相对于 `forge-exporter` 仓库，统一为：

```text
build/<target>/libs/forgeexporter-2.4.0-<target>.jar
```

1.19 使用串行复验后的产物。1.17.1、1.18、1.18.1 使用父会话留下的现有产物。以下哈希标识本次核验时的文件，不承诺其他工作区或后续构建哈希不变。

| 目标 | SHA256 |
| --- | --- |
| forge-1.16.5 | `f2e2742b25219a22059ea7856042728fed11a159aeb5d9d3bff71f0fa4b35edc` |
| forge-1.17.1 | `702fcf0a1e965f5c0794288cbb4001fbbb7fd04c74a3c17bf2c4f6d6ae8c8aab` |
| forge-1.18 | `1e5b44a9533720fae2da04f426a83a5551aeccfbebcdafa3fede22a96bef656e` |
| forge-1.18.1 | `43d4e014e491b03e3242d2c1fafc118949cca533deade0e3f825938dec3626ee` |
| forge-1.18.2 | `3abc07b5d662ad90dec031962ffd83cfe86e04f31255d441c8122c93cee46213` |
| forge-1.19 | `100f112d7fed4dc09502eb4779acbdf320a84df14920210775935585eb03ff7a` |
| forge-1.19.1 | `29069085b85a7d92f41ef069737c7d6ac1fdd3ca68dd4c6af6c1621fc72f6fa7` |
| forge-1.19.2 | `cda875a8ed6bebc85f48ced6e9d5f7763e171dca98e30ec219198d68f9a7d0b3` |
| forge-1.19.3 | `38845a4adb59cd2b402c836241bbbbb7d277ed22a85e95cb52f60207943d2ee0` |
| forge-1.19.4 | `a84868f3c36eda8a0420d5687ba4f62ed49fc6b05261f2348f3f93b936162484` |
| forge-1.20 | `21dd738cbf87fe9f7bab989a6d8f9e82f14e084c81fec4adc11622a8e7e9515f` |
| forge-1.20.1 | `c02e251c9d70d65f49cc650cea96d8d25461b61dcbcaa05e08e3db6681425b6d` |

收尾检查时，本会话所有构建命令均已退出，进程列表未发现仍在运行的 `GradleWrapperMain`、`GradleDaemon` 或 `tools/build.mjs`。未启动服务器，也未停止或重启其他会话的服务。
