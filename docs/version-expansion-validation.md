# 2.4.0 版本扩展验证

## 最终结论

2026-09-05 UTC，将构建矩阵从 8 个目标扩展到 **33 个 Minecraft 正式版本**：12 个 Forge、21 个 NeoForge。最低仍为 1.16.5；1.20.1 及以前使用 Forge，1.20.2 起使用 NeoForge；最新覆盖 26.2。未纳入快照、预发布版或没有对应 Forge 发布物的 Minecraft 1.17。

- **33/33 完整构建及 `verifyArchive` 通过**，可安装产物均为 `2.4.0`。
- **31/33 完整装服验收通过**：24 个稳定加载器目标、7 个 Beta 加载器目标。其中 1.21.5、1.21.6、1.21.7 需要下文记录的绝对世界路径启动参数，不能说默认启动方式已无问题。
- **2 个目标受限**：NeoForge 1.21 / 21.0.167 和 1.21.2 / 21.2.1-beta。指标与配置重载通过，但上游 NightConfig 3.8.0 的配置监听调度器会在重载后阻止 JVM 自然退出，未计入完整通过。
- 矩阵总体为 **25 个稳定加载器、8 个 Beta 加载器**。Beta 状态来自上游，构建或运行通过不能把它变成稳定版保证。

最终独立复核同时检查了 33 个构建日志、当前矩阵、最新运行结果、四份 JAR 身份、GC 前后增长、测试锁和 66 个 TCP 端口。结果为 33 个构建通过、31 个运行通过、2 个受限；失败后的端口清理不记作正常停机成功。

[产物与状态清单](version-expansion-artifacts.json) 保存完整 SHA-256、精确加载器版本、Java 主版本、GC 数值及每轮证据位置。每个哈希均与当前 `build/<target>/libs/forgeexporter-2.4.0-<target>.jar`、实际安装文件、运行证据副本及 `result.json.jarSha256` 一致。清单中的相对路径以仓库根目录为基准；`build/` 内日志和服务器文件是本地忽略文件，不随源码提交。

## 逐目标结果

以下全部构建通过。Java 列是服务端及该目标核心测试使用的主版本，不是运行 Gradle 的 JDK 21。

| 目标 | 固定加载器 | Java | 上游渠道 | 运行结果 | 本轮记录 |
| --- | --- | --- | --- | --- | --- |
| forge-1.16.5 | 36.2.42 | 8 | stable | 通过 | [证据](../build/smoke/forge-1.16.5/runs/2026-09-05T14-01-05.011Z/result.json) |
| forge-1.17.1 | 37.1.1 | 16 | stable | 通过 | [证据](../build/smoke/forge-1.17.1/runs/2026-09-05T14-01-05.017Z/result.json) |
| forge-1.18 | 38.0.17 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.18/runs/2026-09-05T14-03-44.835Z/result.json) |
| forge-1.18.1 | 39.1.2 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.18.1/runs/2026-09-05T14-03-44.885Z/result.json) |
| forge-1.18.2 | 40.3.12 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.18.2/runs/2026-09-05T14-07-10.738Z/result.json) |
| forge-1.19 | 41.1.0 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.19/runs/2026-09-05T14-07-10.746Z/result.json) |
| forge-1.19.1 | 42.0.9 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.19.1/runs/2026-09-05T14-10-15.461Z/result.json) |
| forge-1.19.2 | 43.5.2 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.19.2/runs/2026-09-05T14-10-15.468Z/result.json) |
| forge-1.19.3 | 44.1.23 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.19.3/runs/2026-09-05T14-13-10.766Z/result.json) |
| forge-1.19.4 | 45.4.5 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.19.4/runs/2026-09-05T14-13-10.769Z/result.json) |
| forge-1.20 | 46.0.14 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.20/runs/2026-09-05T14-16-35.433Z/result.json) |
| forge-1.20.1 | 47.4.23 | 17 | stable | 通过 | [证据](../build/smoke/forge-1.20.1/runs/2026-09-05T14-16-35.439Z/result.json) |
| neoforge-1.20.2 | 20.2.93 | 17 | stable | 通过 | [证据](../build/smoke/neoforge-1.20.2/runs/2026-09-05T14-02-41.561Z/result.json) |
| neoforge-1.20.3 | 20.3.8-beta | 17 | beta | 通过 | [证据](../build/smoke/neoforge-1.20.3/runs/2026-09-05T14-02-41.578Z/result.json) |
| neoforge-1.20.4 | 20.4.251 | 17 | stable | 通过 | [证据](../build/smoke/neoforge-1.20.4/runs/2026-09-05T14-10-19.197Z/result.json) |
| neoforge-1.20.5 | 20.5.21-beta | 21 | beta | 通过 | [证据](../build/smoke/neoforge-1.20.5/runs/2026-09-05T14-10-19.201Z/result.json) |
| neoforge-1.20.6 | 20.6.141 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.20.6/runs/2026-09-05T14-13-20.916Z/result.json) |
| neoforge-1.21 | 21.0.167 | 21 | stable | **停机受限** | [证据](../build/smoke/neoforge-1.21/runs/2026-09-05T14-13-20.921Z/result.json) |
| neoforge-1.21.1 | 21.1.249 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.1/runs/2026-09-05T14-18-27.331Z/result.json) |
| neoforge-1.21.2 | 21.2.1-beta | 21 | beta | **停机受限** | [证据](../build/smoke/neoforge-1.21.2/runs/2026-09-05T14-18-27.337Z/result.json) |
| neoforge-1.21.3 | 21.3.97 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.3/runs/2026-09-05T14-13-44.086Z/result.json) |
| neoforge-1.21.4 | 21.4.157 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.4/runs/2026-09-05T14-13-44.086Z/result.json) |
| neoforge-1.21.5 | 21.5.98 | 21 | stable | 通过，绝对世界路径 | [证据](../build/smoke/neoforge-1.21.5/runs/2026-09-05T15-20-32.757Z/result.json) |
| neoforge-1.21.6 | 21.6.20-beta | 21 | beta | 通过，绝对世界路径 | [证据](../build/smoke/neoforge-1.21.6/runs/2026-09-05T15-20-32.766Z/result.json) |
| neoforge-1.21.7 | 21.7.25-beta | 21 | beta | 通过，绝对世界路径 | [证据](../build/smoke/neoforge-1.21.7/runs/2026-09-05T15-24-28.410Z/result.json) |
| neoforge-1.21.8 | 21.8.54 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.8/runs/2026-09-05T14-54-13.508Z/result.json) |
| neoforge-1.21.9 | 21.9.16-beta | 21 | beta | 通过 | [证据](../build/smoke/neoforge-1.21.9/runs/2026-09-05T14-56-58.887Z/result.json) |
| neoforge-1.21.10 | 21.10.64 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.10/runs/2026-09-05T14-56-58.898Z/result.json) |
| neoforge-1.21.11 | 21.11.45 | 21 | stable | 通过 | [证据](../build/smoke/neoforge-1.21.11/runs/2026-09-05T14-59-52.435Z/result.json) |
| neoforge-26.1 | 26.1.0.19-beta | 25 | beta | 通过 | [证据](../build/smoke/neoforge-26.1/runs/2026-09-05T14-59-52.447Z/result.json) |
| neoforge-26.1.1 | 26.1.1.15-beta | 25 | beta | 通过 | [证据](../build/smoke/neoforge-26.1.1/runs/2026-09-05T15-02-31.707Z/result.json) |
| neoforge-26.1.2 | 26.1.2.103 | 25 | stable | 通过 | [证据](../build/smoke/neoforge-26.1.2/runs/2026-09-05T15-02-31.713Z/result.json) |
| neoforge-26.2 | 26.2.0.76 | 25 | stable | 通过 | [证据](../build/smoke/neoforge-26.2/runs/2026-09-05T15-04-55.265Z/result.json) |

## 两类上游问题

### 1.21 / 1.21.2 配置重载后的停机限制

JFR 捕获的创建栈为 `FileWatcher$FsWatcher.run → DebouncedRunnable.run → ScheduledThreadPoolExecutor.schedule → ThreadPoolExecutor.addWorker`，来自加载器 `MC-BOOTSTRAP` 层的 NightConfig Core 3.8.0。它使用默认线程工厂创建非 daemon 调度线程；检查到的配置卸载路径只移除监听，不关闭该调度器。

两个版本有 exporter、无 exporter 的四个对照都在配置变更后复现：世界保存结束，游戏及指标端口关闭，但 JVM 超过 45 秒不退出。无 exporter 且不修改配置的 1.21 对照在 1.601 秒自然退出 0。详见 [停机诊断](shutdown-expansion-diagnosis.md)。

没有修改上游库、擅自关闭全局共享 watcher，或用 `System.exit` / 强杀制造通过。两个原 smoke 结果继续保留为失败。生产环境优先使用已完整通过的 1.21.1 或合适的 1.21.3+ 稳定加载器目标；这不是宣称上游问题已修复，也未对所有较旧加载器版本做回退搜索。

### 1.21.5 / 1.21.6 / 1.21.7 世界路径

NightConfig 3.8.2 在原子写入相对路径时，将含父目录的临时文件名再次拼接到父目录。部分世界级 loader 配置被修正写回时触发 `neoforge-server.new.tmp.toml` 重复路径异常。不加载 exporter 的对照及 14 个实际库用例都证明问题独立于本模组。

测试入口只对这三个固定目标追加：

```text
--universe <服务端目录的绝对路径>/.
```

末尾 `/.` 必须保留。它仍指向同一世界，不是另建世界或创建错误嵌套目录；规范化掉点会触发该世代 Main 的另一处世界目录字符串校验。对于从服务端目录运行的官方脚本，可使用：

```sh
bash run.sh nogui --universe "$PWD/."
```

这只改变世界根路径的表示，不修改存档内容或替换加载器库。详细红例、默认路径失败、规范化绝对路径失败及带点绝对路径成功的对照见 [路径诊断](nightconfig-expansion-diagnosis.md)。

修正 `tools/smoke-launch.mjs` 后，三个目标都执行了完整 smoke，GC 均为 1→2，配置 off/on、stop 退出 0、双端口关闭。当前/安装/证据/结果四份哈希一致。完整重跑日志为 `build/verification-2.4.0/neoforge-<版本>.path-fix.smoke.log`；原失败记录没有覆盖。此结果取代分组首次验证报告中这三个目标的启动失败状态，不改写其历史。

## 构建与测试

- 统一入口 `tools/build.mjs` 使用 Node.js 18+，固定 JDK 21 运行 Gradle；目标选择 Gradle 8.13 或独立的 9.2.1。26.x 用 Java 25，1.17.1 用 Java 16，其余按矩阵选择 Java 8/17/21。
- 共享核心继续由 JDK 17 编译为 Java 8 字节码。模组 ID、配置键、默认值和监控指标没有改变；Java 8/16 使用 JDK TCP，Java 17+ 使用原 Jetty 传输。
- `core`、共享适配器和 Jetty 的 **40 项 Java 测试**重新执行通过，分别为 23、3、14，XML 报告失败/错误均为 0。每个游戏目标还在自身 Java 版本上运行核心测试，覆盖 8/16/17/21/25。
- **80 项 Node 测试**通过：构建入口 10、矩阵及 API 分界 36、实际服务端参数构造 34。路径回归先得到三个预期失败，再修正并通过；未通过放宽 Done 或退出检查隐藏启动失败。
- 不同 target 的共享模块输出隔离到 `build/<target>/shared/`，修复本轮出现的并行测试报告写入冲突。同一 target 不支持重复并发。人为用外部 init 脚本改回公共输出目录时，根 `check` 按预期拒绝；移除该注入后通过。Gradle 8 两目标和 Gradle 9 一目标并行复验通过。
- Forge 1.19.4+ 改用实际读取的 `forge:client_resources_pack_format` / `forge:server_data_pack_format`；1.19.3 及以前保留旧字段。归档检查同时验证字段和值，不再只比较已被忽略的旧字段。
- NeoForge 1.20.4 的旧 NeoGradle 路径可重复地在原版补丁阶段失败。切换受支持的 ModDev 后，CI 模式、本地完整模式及装服均通过；未声称定位了 NeoGradle 内部的具体缺陷。1.20.2、1.20.3、1.20.5 因发布物能力限制保留 NeoGradle。
- CI 读取同一矩阵，运行构建、归档和目标 JVM 核心测试。运行 smoke 的 EULA 需要用户事先接受，CI 没有代接受 EULA 或宣称远程装服验证已执行。

仓库根目录下的典型命令：

```sh
node tools/build.mjs -Ptarget=forge-1.17.1 -PcoreTestJavaVersion=16 build --max-workers=2
node tools/build.mjs -Ptarget=neoforge-26.2 -PcoreTestJavaVersion=25 build --max-workers=2
node tools/build.mjs -Ptarget=core build --rerun-tasks --max-workers=2
node --test tools/*.test.mjs
node tools/smoke-server.mjs --target neoforge-1.21.5 --eula-file run/eula.txt --force-gc
```

JDK 非标准位置须通过 `JAVA_HOME_<主版本>_X64` 指定。正式产物在 `build/<target>/libs/`，薄 JAR 不可安装。所有构建日志位于 `build/verification-2.4.0/`；最终审计程序和 JSON 同目录留存。

## 验证边界

完整运行通过指：官方安装后的隔离服务端 Done、真实 Minecraft/JVM 样本、有效 tick、非空公共标签、强制 GC 计数增长、实体指标关闭/恢复、控制台 stop 退出 0、端口关闭。不是只加载了模组，也不是开发启动。

所有原生产 `run/` 世界、配置和 EULA 未修改。测试仅复制已有接受声明，在 `build/smoke/` 和 `build/diagnostics/` 工作。最终审计时 33 个 smoke 锁均无残留，66 个记录端口均拒绝连接；诊断进程也已清理。失败试验中的进程清理与正常停机明确分开。

没有测试真实玩家登录、客户端联机、大型整合包、长时间压力、生产存档持久化或公网安全部署。测试采用低视距、回环地址、无玩家和 `sync-chunk-writes=false`，不证明同步写入时的停机耗时。Forge 1.17.1、1.18、1.18.1 未生成独立 debug.log，只扫描实际存在的 server/latest 日志，不把缺失日志计为通过。SLF4J NOP、个别 NeoForge 原生网络/调试日志告警仍如实保留。

本报告为最终汇总。分组的详细日志、JDK 版本、哈希与中间失败见 [Forge](version-expansion-final-forge.md)、[Neo A](version-expansion-final-neo-a.md)、[Neo B](version-expansion-final-neo-b.md)、[Neo C](version-expansion-final-neo-c.md)。首次构建记录及 `2.3.0` 历史文档保留原阶段证据，不能替代这里的新产物结论。官方版本与 API 来源见 [版本研究](version-expansion-research.md)。
