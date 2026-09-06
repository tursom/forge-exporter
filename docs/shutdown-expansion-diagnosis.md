# NeoForge 1.21 / 1.21.2 正常停机阻断诊断

## 结论

2026-09-05 完成限定范围诊断，**根因已定位到这两个安装共同携带的 NightConfig Core 3.8.0 配置文件监听调度器，不是 exporter 自有的 Jetty/Micrometer 线程未关闭。**

`FileWatcher$FsWatcher.run()` 使用 `Executors.newScheduledThreadPool(1)` 创建调度器，第一次受监听文件变更通过 `DebouncedRunnable.run()` 调用 `schedule()` 时启动默认工厂生成的 **非 daemon 工作线程**。正常 Minecraft `stop` 后该调度器仍未 shutdown，工作线程在空的 `DelayedWorkQueue.take()` 中等待，阻止 JVM 自然退出。

**两个目标临时移除 exporter、`mods/` 为空后，重载 NeoForge 自己的 `neoforge-common.toml`，仍然保存完世界但超过原 45 秒 stop 预算不退出。** 有 exporter 时线程名为 `pool-5-thread-1`，无 exporter 时变为 `pool-4-thread-1`；JFR 证明它们具有相同创建来源，不能将线程池序号当成归属。

本次仅诊断，未修生产代码、矩阵、Loader 依赖、缓存、现有 smoke 脚本或记录。未重跑全矩阵，未构建，未提交或 push。原两个 smoke 的 `failed` 结论仍然成立，不能改称正常停机通过。

## 范围与隔离

先完整阅读 `diagnosing-bugs` skill、[Neo-A 最终验证](version-expansion-final-neo-a.md)，核对两份原始失败结果和保存后的线程转储。仓库未找到 `CONTEXT.md` / `AGENTS.md`。已有工作区改动全部保留。

原始证据分别为：

- `build/smoke/neoforge-1.21/runs/2026-09-05T14-13-20.921Z/`：Done、metrics、GC 增量、reload off/on 全部通过；`server.log:68` 已保存全部维度，`:356` 出现非 daemon `pool-5-thread-1`，stop 超时。
- `build/smoke/neoforge-1.21.2/runs/2026-09-05T14-18-27.337Z/`：同样所有运行检查通过；`server.log:67` 已保存全部维度，`:364` 为相同类型的空闲调度线程，stop 超时。

为同时满足“相同安装对照”和“不改已有 smoke”，将这两个完整的 `build/smoke/<target>/server` **独立复制**到 `build/diagnostics/shutdown-expansion/<target>/server`。复制时逐文件 SHA-256 与源安装一致，无硬链接、软链接、下载、重新安装或依赖替换。复制 `.smoke-installed.json` 是保存原安装的真实记录，不是新造安装/缓存成功标记。

每个目标后续实验始终使用这一个诊断安装目录及其原 `unix_args.txt`。每次启动前从诊断 baseline 恢复 scratch 世界和配置，审计确认同目标所有实验的初始世界、配置哈希、libraries 汇总哈希完全一致。无 mod 实验通过 `rename` 临时将唯一 exporter JAR 移到安装目录外，`finally` 恢复，恢复后校验哈希。源 smoke 的 JAR 从未移走。

所有文件写入只发生于本新增文档和 `build/diagnostics/`。真实 `run/world/config` 未写入；原 `build/smoke` 整个目标目录包含安装和失败 runs，经实验前后清单核验无变化。

| 目标 | NeoForge | FML Loader | 游戏 JDK | 游戏 / 指标临时端口 |
| --- | --- | --- | --- | --- |
| neoforge-1.21 | 21.0.167 | 4.0.23 | OpenJDK 21.0.12.1+1 | 42777 / 34193 |
| neoforge-1.21.2 | 21.2.1-beta | 4.0.29 | OpenJDK 21.0.12.1+1 | 40953 / 45131 |

端口由 `127.0.0.1:0` 分配，同目标各轮复用并在启动前检查空闲。游戏和 exporter 配置均绑定 `127.0.0.1`，query/RCON 关闭，原 scratch 的 LAN 广播关闭配置保留。所有游戏实验串行，最多 **1 个游戏 JVM + 1 个短命 JDK 诊断工具 VM**。游戏内存 `-Xms256M -Xmx2G`；每次 runner 210 秒总时限、220 秒兜底清理，启动预算 90 秒、stop 预算仍为 45 秒；外层每个工具调用 timeout 均为 300 秒。

## 反馈循环与最小化

新增工具：[runner.mjs](../build/diagnostics/shutdown-expansion/runner.mjs)。从仓库父目录 `/root/dev/mc` 执行的首个复现命令：

```bash
node forge-exporter/build/diagnostics/shutdown-expansion/runner.mjs run neoforge-1.21 with exporter
```

实际结果为退出码 **1**，关键输出：

```json
{
  "reloadOff": true,
  "reloadOn": true,
  "stopWaitMs": 45106,
  "allDimensionsSaved": true,
  "gracefulStop": false,
  "portsOpenBeforeCleanup": { "game": false, "metrics": false },
  "verdict": "RED: saved worlds but JVM alive after stop budget"
}
```

该命令覆盖实际安装的正常 stop 路径，以进程退出而非“Done/端口关闭”判定成功，不包含构建、下载、强制 GC 或全套 metrics 验证。单次约一分钟，主要耗时是保留原有 45 秒 stop 判定；没有为追求更快反馈改变原症状阈值。

在读取创建栈前列出三项可证伪假设：exporter 重载泄漏、Loader 共用配置监听调度器泄漏、与重载无关的启动后台线程。随后用空 mods、相同 Loader 配置刺激以及不改配置的对照区分它们。

`exporter` 刺激是关闭并恢复 `entities`，等待指标确认 off/on。`loader` 刺激只给 `config/neoforge-common.toml` 添加一个注释，再恢复原字节，两次间隔 2.5 秒，不改变任何配置语义；`debug.log` 可见真实 `ConfigWatcher` 重载。`idle` 不修改配置。前后 Thread.print 与 JFR 均保存。

| 目标 | exporter | 刺激 | stop 等待 | 结果 / 阻断线程 |
| --- | --- | --- | --- | --- |
| 1.21 | 有 | exporter entities off/on | 45.106s | RED，pool-5-thread-1 #96 |
| 1.21 | 无 | 不改配置 | 1.601s | **GREEN，自然退出 0**，无该调度工作线程 |
| 1.21 | 无 | NeoForge common 注释往返 | 45.132s | RED，pool-4-thread-1 #90 |
| 1.21 | 有 | 同一 NeoForge common 注释往返 | 45.092s | RED，pool-5-thread-1 #92 |
| 1.21.2 | 有 | NeoForge common 注释往返 | 45.060s | RED，pool-5-thread-1 #95 |
| 1.21.2 | 无 | 同一 NeoForge common 注释往返 | 45.063s | RED，pool-4-thread-1 #91 |

全部六次均 Done、保存全部维度。五次 RED 在清理前双端口均已关闭、游戏 Server thread 已结束，但非 daemon 调度线程仍存活。无 exporter 组的启动 mod 列表不含 exporter，指标端口不监听；复用世界会报告 `forgeexporter (version 2.4.0 -> MISSING)`，这是预期卸载告警，不是 exporter 被实际加载。相同世界在 1.21 idle 组可自然退出。

结论不要求“无 exporter、不修改文件也必然挂住”：本次验证的是**被监听配置发生变更后**的停机阻断。无变更的 1.21 对照排除了“仅启动 watcher 就必然阻断”的解释。1.21.2 在确认同源根因后未再加 idle 或重跑 exporter 全套检查；没有做概率/压力稳定性宣称，也没有进一步删除世界数据。

## JFR 创建来源

JDK 21 从启动即录制，避免错过线程创建事件；设置文件为 [threads.jfc](../build/diagnostics/shutdown-expansion/threads.jfc)：

```xml
<event name="jdk.ThreadStart">
  <setting name="enabled">true</setting>
  <setting name="stackTrace">true</setting>
</event>
```

额外启用 `jdk.ThreadEnd`，JVM 参数包含 `-XX:FlightRecorderOptions=stackdepth=128` 及 `-XX:StartFlightRecording=name=shutdown,settings=<threads.jfc>,filename=<exit.jfr>,dumponexit=true`。stop 前主动 dump `prestop.jfr`；45 秒后进程仍存活时，**在发送任何清理信号之前** dump `blocked.jfr`。归属结论使用该文件，不使用 SIGTERM 退出后才写出的录制。

用同一 JDK 的 `jfr print --json --stack-depth 128 --events jdk.ThreadStart,jdk.ThreadEnd <blocked.jfr>` 解析。所有五次阻断的 ThreadStart 栈均 `truncated=false`，调用方向如下，数字为 JFR 携带的源代码行号：

```text
父线程 config-file-watcher-0-0
  java.lang.Thread.run:1583
  java.lang.Thread.runWith:1596
  com.electronwill.nightconfig.core.file.FileWatcher$FsWatcher.run:554
  com.electronwill.nightconfig.core.file.DebouncedRunnable.run:34
  java.util.concurrent.ScheduledThreadPoolExecutor.schedule:562
  java.util.concurrent.ScheduledThreadPoolExecutor.delayedExecute:346
  java.util.concurrent.ThreadPoolExecutor.ensurePrestart:1609
  java.util.concurrent.ThreadPoolExecutor.addWorker:953
  jdk.internal.vm.SharedThreadContainer.start:152
  java.lang.System$2.start:2578
新线程 pool-5-thread-1（有 exporter）或 pool-4-thread-1（无 exporter）
```

JFR 还记录了 watcher 自身的创建链：`ConfigTracker.loadConfigs → openConfig:144 → FileWatcher.addWatch:168 → addOrPutWatch:273 → lambda$addOrPutWatch$1:281`，由 `modloading-sync-worker` 启动。因此既有工作线程的直接创建者证据，也有 Loader 注册文件监听的上游来源。

具体关联示例，日期均为 2026-09-05，以下时间使用 JFR 的 UTC+08:00：

- **1.21 原症状简化复现**：22:54:41.370 写 exporter 配置；22:54:41.371218829 创建 `pool-5-thread-1`，Java ID **96**、OS TID **357587**，父 watcher Java ID **60**。stop 后 `threads-after-stop.txt:468` 中仍是同一 Java ID/TID，非 daemon。
- **1.21 无 exporter**：22:57:14.840 写 Loader 配置；22:57:14.841219153 创建 `pool-4-thread-1`，Java ID **90**、OS TID **367826**，父 watcher ID **58**。stop 后仍存活。
- **1.21.2 有 exporter**：23:00:05.344 写 Loader 配置；23:00:05.345202918 创建 `pool-5-thread-1`，Java ID **95**、OS TID **375766**，父 watcher ID **60**。stop 后仍存活。
- **1.21.2 无 exporter**：23:01:24.655 写 Loader 配置；23:01:24.656303285 创建 `pool-4-thread-1`，Java ID **91**、OS TID **378930**，父 watcher ID **58**。`debug.log:386` 在 23:01:25.156 记录该线程执行 `Config file neoforge-common.toml changed, re-loading`，`:388` 记录恢复时的第二次重载；23:01:30 已保存所有维度，45 秒后 `threads-after-stop.txt:456` 仍是同一线程。

五次阻断线程均在刺激前转储中不存在，在阻断转储中存在，清理前录制无对应 ThreadEnd。阻断转储中带 Java thread ID 的非 daemon 线程仅剩 **DestroyJavaVM 和该 pool 工作线程**，无 exporter Jetty 非 daemon 残留。Thread.print 的 `DelayedWorkQueue.take:1170` 只用于证明停机时状态；归属来自上面的 ThreadStart 创建栈和模块位置，不是空闲栈猜测。

JFR 栈帧的实际加载模块为 **`com.electronwill.nightconfig.core@3.8.0`**，类加载器 **`MC-BOOTSTRAP`**，模块位置指向该安装的 `libraries/com/electronwill/night-config/core/3.8.0/core-3.8.0.jar`，不是 exporter shaded JAR。两目标该库 SHA-256 相同：

```text
82de286396fbc640205a7eebe1e4a05a7e56f7915e6ee207680cbf3bd12cbc5c
```

完整模块位置、父/子线程、未截断帧与转储关联在各轮 `provenance.json`，原始 JFR 和 `thread-events.json` 同目录保留。

## 库实现解释

只对上述**实际安装字节**及实际 JDK 执行 `javap -p -c -l`，没有下载源码或依据其他版本推断。反汇编保存在 [bytecode](../build/diagnostics/shutdown-expansion/bytecode)。这里区分“executor 对象创建”与“首次任务导致线程启动”，JFR 的 ThreadStart 不会记录早已返回的 executor 构造调用。

1. `FileWatcher.lambda$addOrPutWatch$1`，原源码第 **280** 行，明确对 watcher 调用 `Thread.setDaemon(true)`；这并不能保证其线程池也是 daemon。证据 `neoforge-1.21-nightconfig.txt:774` 附近。
2. `FileWatcher$FsWatcher.run`，原源码第 **460** 行，在 bytecode offset **0–4** 调用 **`Executors.newScheduledThreadPool(1)`**，未传自定义 ThreadFactory。证据同文件 `:964` 起。两份 NightConfig JAR 完全同哈希。
3. JDK `Executors.newScheduledThreadPool(int)` 构造 `ScheduledThreadPoolExecutor(int)`，使用默认线程工厂。`Executors$DefaultThreadFactory.newThread` 在原源码第 **695–696** 行检查 daemon 属性并执行 **`setDaemon(false)`**，即便创建者是 daemon 也会改为非 daemon。证据 `jdk-executors.txt:485` 起。这正是本问题容易被“父线程是 daemon”误判的地方。
4. 受监听文件变更后，`FsWatcher.run:554 → DebouncedRunnable.run:34 → schedule` 启动核心工作线程；回调执行完不代表 executor shutdown，核心线程继续等空队列。JFR 与 stop 后同 ID 转储共同证明该生命周期。
5. `FsWatcher.run` 仅在收到停止控制消息、跳出主循环后，在原源码第 **574** 行执行 `ScheduledExecutorService.shutdown()`（bytecode offset **569**）。`FileWatcher.stop()` / `stopFuture()` 会投递 poison 消息并中断 watcher 线程组。证据 `neoforge-1.21-nightconfig.txt:554`、`:1189`。**不是库完全没有停止 API，而是本次正常服务端停机没有使共享 watcher 的调度器走到这一关闭结果。**
6. 两份 FML Loader 的 `ConfigTracker.closeConfig → unload(Path)` 检查到的关闭逻辑只调用 **`FileWatcher.defaultInstance().removeWatch(path)`**，并非 `stop()` / `stopFuture()`。`removeWatch` 处理删除对应 handler / 取消 WatchKey，不关闭整个 executor；不能用“配置已卸载”替代线程池终止。证据两份 `*-configtracker.txt` 中的 `unload` 方法及 NightConfig 的控制消息分支。

因此这是 **Loader 所用共享文件监听器的非 daemon 调度线程与停机生命周期不匹配**。原 smoke 的 exporter 配置热重载只是触发了公共基础设施缺陷；强制 GC、metrics scrape、Jetty 重启都不是必要条件。

## 给父任务的建议

本诊断按要求停在证据和方案交接，未执行修复或修改依赖。

- 优先在 NightConfig / Loader 所属层修正：使 watcher 内的调度线程与 watcher 的后台 daemon 语义一致，或由 Loader 在专用服务端进程最终结束前显式、有界地关闭其拥有的 watcher/executor。方案选择需由父任务与上游生命周期约束决定，本次不声称任何新库版本已修复。
- 不建议 exporter 在自身停止回调中直接 `FileWatcher.defaultInstance().stop()`。它是 Loader 和其他 mod 共用的全局资源，可能中断其他配置回调；`stop` 后实例会拒绝继续使用，需考虑集成服务器、同 JVM 再开世界以及其他模组仍需监听的场景。
- 不把 JVM shutdown hook 作为唯一修复位置：自然退出正被非 daemon 线程拦住，等 JVM 开始 shutdown 才做清理可能已经太晚。也不把单纯 `removeWatch`、增大 stop 超时、禁用 reload、System.exit 或进程终止视为修复。
- 父任务未来修正后的回归应保留这条真实安装测试：无 exporter 时修改受监听的 NeoForge 配置，再 stop，必须在预算内自然退出 **0**，并确认线程和端口释放；同时重跑有 exporter 的 entities off/on → stop。单测若只验证 exporter endpoint.close，不覆盖实际泄漏模式。
- 发布/兼容矩阵继续保留两个精确 pin 的停机阻断。可以将根因归类为 Loader/NightConfig 基础设施问题，但不能据此豁免正常退出要求或回填原 failed 为 verified。

未进行修复，因此 skill 的“原复现变绿、回归通过”阶段不适用；此处交付的是已确认根因和可继续使用的红色回归入口，不是假称已解决。

## 证据索引

公共根目录为 `build/diagnostics/shutdown-expansion/`，各轮位于 `<target>/<下表目录>/`。五份 `blocked.jfr` 均在清理信号之前保存；每轮还有 `prestop.jfr`、`exit.jfr`、`server.log`、`debug.log`、`threads-before.txt`、`threads-prestop.txt`、`thread-starts.txt`、`thread-events.json`、`provenance.json`、`result.json`；RED 另含 `threads-after-stop.txt`。

| 目标 | 证据目录 |
| --- | --- |
| 1.21 exporter 重载 | [with-exporter-2026-09-05T14-54-27.899Z](../build/diagnostics/shutdown-expansion/neoforge-1.21/with-exporter-2026-09-05T14-54-27.899Z) |
| 1.21 无 mod idle | [without-idle-2026-09-05T14-56-30.469Z](../build/diagnostics/shutdown-expansion/neoforge-1.21/without-idle-2026-09-05T14-56-30.469Z) |
| 1.21 无 mod Loader 重载 | [without-loader-2026-09-05T14-57-00.598Z](../build/diagnostics/shutdown-expansion/neoforge-1.21/without-loader-2026-09-05T14-57-00.598Z) |
| 1.21 有 mod Loader 重载 | [with-loader-2026-09-05T14-58-26.590Z](../build/diagnostics/shutdown-expansion/neoforge-1.21/with-loader-2026-09-05T14-58-26.590Z) |
| 1.21.2 有 mod Loader 重载 | [with-loader-2026-09-05T14-59-51.609Z](../build/diagnostics/shutdown-expansion/neoforge-1.21.2/with-loader-2026-09-05T14-59-51.609Z) |
| 1.21.2 无 mod Loader 重载 | [without-loader-2026-09-05T15-01-13.908Z](../build/diagnostics/shutdown-expansion/neoforge-1.21.2/without-loader-2026-09-05T15-01-13.908Z) |

[汇总审计 audit.json](../build/diagnostics/shutdown-expansion/audit.json) 与 [分析工具 analyze.mjs](../build/diagnostics/shutdown-expansion/analyze.mjs) 保存模块来源、JAR 哈希、实验初始配置/世界/库一致性和最终清理状态。两个目标的 `source-before.json` 是原 smoke 全目录文件哈希清单，`setup.json` 记录源目录、安装 pin、隔离端口及 baseline 恢复范围。证据在 ignored build 目录，父任务归档时需单独保留。

## 清理确认

五次 RED 均在判定失败、完成 Thread.print 和 JFR.dump 后，仅对 runner 创建的独立进程组发送 **SIGTERM 作失败清理**，均结束于 **143**；本次未触发 SIGKILL 兜底。143 不记为正常退出，更不是修复成功。唯一 GREEN 是 idle 对照自身退出 **0**，无清理信号。

最终独立审计结果：

- 两个诊断安装的 exporter JAR 已恢复，哈希分别仍为 `48d35fcf68c8a4a4537b2b849b561d7b32c9b6ed8f9377cac6befa31a58e7df1`、`592f9eab75d29781f12a823c8c2eed4cbc9077da6952f600fe22fb7f48383afb`；安装外无 `exporter-held.jar`。
- 原两个 `build/smoke` 目标所有源文件哈希未变化，无原 smoke 锁、无诊断 runner 锁。
- `/proc` 检查无这两个原 scratch 或诊断安装的进程残留；每轮持有的进程组均已消失。
- 四个临时端口均拒绝连接，`ss -ltnp` 无对应监听，`lslocks` 无对应目录的内核文件锁。
- 常规世界 `session.lock` 文件保留，不把文件存在误当成活动锁，也未删除真实世界锁文件。

**最终状态：根因已确认、对照完成、JAR 恢复、进程/锁/监听清理完成；生产修正交由父任务。**
