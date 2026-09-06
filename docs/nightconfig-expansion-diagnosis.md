# NightConfig 扩展版本启动诊断

> 后续状态：诊断提出的路径处理已加入 smoke 参数构造，并为 1.21.5、1.21.6、1.21.7 完成完整复验。当前通过结果见 [整体扩展验证](version-expansion-validation.md)；本文保留定位过程中各次失败与有限对照的原始范围。

## 结论

2026-09-05 UTC，仅诊断 `neoforge-1.21.5`（NeoForge 21.5.98 / FML 7.0.13）与 `neoforge-1.21.6`（NeoForge 21.6.20-beta / FML 9.0.2）。运行 JDK 为 `/usr/lib/jvm/java-21-openjdk/bin/java`，实服日志报告 OpenJDK 21.0.12.1+1。

**原始故障是 NightConfig 3.8.2 的相对路径原子写入缺陷，smoke 的部分世界级配置触发了该路径，不是 exporter 故障。** 直接使用两个安装目录内的真实 core/toml 3.8.2 JAR，不加载 Minecraft、NeoForge 或 exporter，也能得到完全相同的重复路径 `NoSuchFileException`。两个版本空 mods 的实服对照同样复现。

**仅加规范化绝对 `--universe <serverDir>` 并不能修复启动。** 两个版本、有无 exporter，均被服务端另一处世界目录字符串校验提前拒绝。保留同一世界、同一配置，仅改为 `--universe "${serverDir}/."` 后，两个版本带 exporter 均达到 Done、指标 HTTP 200、stop 退出 0、双端口关闭。`/.` 是同一已有目录的路径写法，不是额外世界、嵌套目录或库补丁。

本次是诊断与启动对照，**不是完整 smoke 通过**。未执行 GC、重载 off/on、完整指标及标签验收；这些必须由父修改 harness 后另跑，不能把本报告替代最终 smoke。

## 原始失败证据

已阅读 `tools/smoke-server.mjs`、`docs/version-expansion-final-neo-b.md` 和以下最终日志全文；仓库未发现 `CONTEXT.md` 或区域 ADR。遵循 diagnosing-bugs skill：先构造红色反馈回路，再做单变量对照和字节码定位。

| 目标 | 原始最终日志 | 精确症状 |
| --- | --- | --- |
| 1.21.5 | [server.log](../build/smoke/neoforge-1.21.5/runs/2026-09-05T14-17-14.207Z/server.log) | 第 40 行 WritingException，第 55 行重复路径 |
| 1.21.6 | [server.log](../build/smoke/neoforge-1.21.6/runs/2026-09-05T14-17-14.211Z/server.log) | 第 40 行 WritingException，第 55 行重复路径 |

```text
Failed to write (REPLACE_ATOMIC) the config to: ./smoke-world/serverconfig/neoforge-server.toml
Caused by: java.nio.file.NoSuchFileException:
./smoke-world/serverconfig/./smoke-world/serverconfig/neoforge-server.new.tmp.toml
```

原 harness 同时在 `config` 与 `smoke-world/serverconfig` 预写：

```toml
[server]
advertiseDedicatedServerToLan = false
```

两个文件的输入 SHA-256 均为 `91799659cad451c40d5ca0b7f064618e906d526a6d3576f71dd57d07a8372e7d`。日志显示世界目录中的文件被选作 override，因配置项不完整而修正，随后 `ConfigTracker.writeConfig` 调用 `TomlWriter.write(..., REPLACE_ATOMIC)`。失败路径不是 `config/forgeexporter-common.toml`，后者在原日志中是绝对路径。

## 库级最小复现

诊断目录统一为仓库下 `build/diagnostics/nightconfig/`，以下简称 D。源码及 runner 均仅存放在此调试目录：

- [NightConfigPathRepro.java](../build/diagnostics/nightconfig/NightConfigPathRepro.java)：创建一条内存 TOML 配置，调用真实 `TomlWriter.write`；只创建正确目标的父目录，写入后核验值。没有修复库或创建错误重复目录。
- [library-runner.mjs](../build/diagnostics/nightconfig/library-runner.mjs)：每个目标执行 7 个单变量用例，逐例保留命令、cwd、JAR 哈希、退出码、耗时与完整异常。
- [initial-red.log](../build/diagnostics/nightconfig/initial-red.log)：先于字节码分析执行的初始失败记录，原始 Java 退出 1。
- [library-results.json](../build/diagnostics/nightconfig/library-results.json)：14 个用例的机器可读结果。每例约 0.39–0.85 秒，所有判定符合预期。

从仓库根目录执行反馈回路：

```sh
node build/diagnostics/nightconfig/library-runner.mjs
```

输出包括：

```text
neoforge-1.21.5 relative-atomic-1: exit=1 matched=true
neoforge-1.21.5 normalized-atomic: exit=1 matched=true
neoforge-1.21.5 absolute-atomic: exit=0 matched=true
neoforge-1.21.5 relative-replace: exit=0 matched=true
```

runner 返回 0 表示**缺陷特征断言匹配**，并不表示库修复；其中相对路径 Java 子进程仍返回 1。失败断言要求精确命中重复路径 `NoSuchFileException`，不能由任意非零退出代替。

| 路径 / 模式 | 两个目标各自结果 | 排除或确认 |
| --- | --- | --- |
| `./smoke-world/serverconfig/neoforge-server.toml` / ATOMIC，第 1、2 次 | 均退出 1，同一重复路径 | 确定性；无需服务器和 mod |
| `smoke-world/serverconfig/neoforge-server.toml` / ATOMIC | 退出 1，父目录仍重复 | 去掉 `./` / normalize 无效 |
| 同一目标的绝对路径 / ATOMIC | 退出 0，内容验证通过 | 不是目录权限或不支持原子移动 |
| 原相对路径 / REPLACE | 退出 0，内容验证通过 | 故障限于本次原子写入分支 |
| 仅 `neoforge-server.toml` / ATOMIC | 退出 0，内容验证通过 | 相对父目录参与错误拼接 |
| 成功写入后，再以原相对路径 / ATOMIC 写同一文件 | 退出 1，同一重复路径 | 目标文件已存在也不能消除缺陷 |

逐例日志与真实库的 `javap -c -p` 输出分别保存在 `D/neoforge-1.21.5-library-1X6of1/`、`D/neoforge-1.21.6-library-OEyGuM/`。

两个安装目标使用的库字节相同：

| JAR | SHA-256 |
| --- | --- |
| core-3.8.2.jar | `389d9b25bbaa794dd31c8c3e6e00f1a229d638333521b8ac0b4ec5a28a4e9bf3` |
| toml-3.8.2.jar | `7e9aa218d9ed156fb6c621a4a3c66bef3a7ec351757527590aa994d019bb36fd` |

## 准确缺陷与 fixture 因素

初次复现后按顺序检验了四个假设：相对父目录重复拼接、`./` 规范化问题、部分 fixture 触发写回、exporter 参与触发。结果支持第一和第三项，排除第二和第四项作为本次错误来源。

安装库字节码明确显示：

```java
// 对实际字节码的等价摘录，不是本次修改。
String tempName = IoUtils.tempConfigFileName(file);
Path tempFile = file.resolveSibling(tempName);
Files.newOutputStream(tempFile, WRITE, CREATE, TRUNCATE_EXISTING);
```

`IoUtils.tempConfigFileName` 使用 **`file.toString()`** 而不是仅文件名，并在扩展名前插入 `.new.tmp`。因此对原输入返回 `./smoke-world/serverconfig/neoforge-server.new.tmp.toml`，已包含父目录。`resolveSibling` 再将相对字符串接到父目录，形成日志中的双重路径。

绝对输入生成绝对临时路径，`resolveSibling` 对绝对参数直接采用该路径，因而成功。仅文件名没有父目录可重复；非原子模式不走临时文件路径分支。异常发生于 `Files.newOutputStream`，尚未执行原子 `Files.move`，不是跨文件系统原子移动问题。

FML 7.0.13 / 9.0.2 字节码分别保留为 `D/ConfigTracker-7.0.13.javap.txt`、`D/ConfigTracker-9.0.2.javap.txt`。`loadConfig` 检查 spec，不完整时 backup、correct、writeConfig；writeConfig 固定使用 REPLACE_ATOMIC。部分 fixture 是本次确定性触发条件，但即使无 fixture 解析、无 spec 校验，直接库写入仍失败，所以不能把根因说成 TOML 内容错误，更不能归因 exporter。

完整配置可能暂时避开启动时的修正写回，但不能保证之后的保存不触发问题。本次未通过补全配置、删除世界 override、补齐错误目录或替换依赖来制造成功。

## 同世界同配置实服对照

[server-runner.mjs](../build/diagnostics/nightconfig/server-runner.mjs) 不调用或修改正式 smoke harness。仅从两个已失败 scratch 复制世界、config、mods、已有 EULA、server.properties 和用户列表，并独立复制安装 libraries；不硬链接回源目录。服务端 cwd 固定为 `D/<target>/server`，其 libraries 软链接仅指向 D 内的独立库副本。

首次准备仅为安全隔离更换 game / metrics 回环端口。此后每次从同一 baseline 恢复全部输入，`level-name=smoke-world`、种子、视距、同步写入设置和 TOML 内容保持一致；不是让成功用例读失败用例已修正的配置。每次 `inputs.json` 和 `sameWorldAndConfig=true` 验证除 mods 变量外全部文件哈希相同。

baseline 是原失败后的 scratch 快照，包含当时 `level.dat` 和 loader 已修正的 exporter 公共配置；不是宣称还原安装前空目录。世界级 `neoforge-server.toml` 保持原始部分 fixture。旧 exporter JAR 哈希与最终报告 H3/H4 一致。

命令示例（逐次执行，不并发本组服务端）：

```sh
node build/diagnostics/nightconfig/server-runner.mjs neoforge-1.21.5 relative-exporter
node build/diagnostics/nightconfig/server-runner.mjs neoforge-1.21.5 relative-empty
node build/diagnostics/nightconfig/server-runner.mjs neoforge-1.21.5 absolute-empty
node build/diagnostics/nightconfig/server-runner.mjs neoforge-1.21.5 absolute-exporter
node build/diagnostics/nightconfig/server-runner.mjs neoforge-1.21.5 absolute-dot-exporter
```

1.21.6 同样执行这五个场景。`absolute-empty` / `absolute-exporter` runner 返回 1，保留未达到预期启动成功的事实；未重写这些结果。

| 场景 | 额外启动参数 | 两个版本结果 |
| --- | --- | --- |
| relative-exporter | 无 | 无 Done，重复路径 WritingException |
| relative-empty | 无，仅移出诊断 mods | 无 Done，同一 WritingException；排除 exporter |
| absolute-empty | `--universe <serverDir>` | 无 Done，Invalid world directory，未触达 NightConfig |
| absolute-exporter | `--universe <serverDir>` | 同上，排除该候选修复 |
| absolute-dot-exporter | `--universe <serverDir>/.` | Done，原配置修正写回成功，HTTP 200，stop 0，双端口关闭 |

**本次 10 台次 Java 均退出 0，包括 8 次失败启动。** 成功判据不能仅依赖退出码或没有 NightConfig 字样，必须同时检查 Done 和具体错误。原 harness 的 Done 检查应保留。

证据根目录为 `D/<target>/`；下列每个目录都含 `server.log`、`launch.json`、`inputs.json`、`result.json` 与 `after/` 配置、世界及可用日志/崩溃现场：

| 场景 | 1.21.5 目录 | 1.21.6 目录 |
| --- | --- | --- |
| relative-exporter | `relative-exporter-2026-09-05T14-57-32.816Z` | `relative-exporter-2026-09-05T14-59-07.105Z` |
| relative-empty | `relative-empty-2026-09-05T14-57-58.596Z` | `relative-empty-2026-09-05T14-59-32.415Z` |
| absolute-empty | `absolute-empty-2026-09-05T14-58-25.454Z` | `absolute-empty-2026-09-05T15-00-12.750Z` |
| absolute-exporter | `absolute-exporter-2026-09-05T15-00-44.384Z` | `absolute-exporter-2026-09-05T15-01-07.735Z` |
| absolute-dot-exporter | `absolute-dot-exporter-2026-09-05T15-05-13.043Z` | `absolute-dot-exporter-2026-09-05T15-05-38.343Z` |

成功日志：[1.21.5](../build/diagnostics/nightconfig/neoforge-1.21.5/absolute-dot-exporter-2026-09-05T15-05-13.043Z/server.log)、[1.21.6](../build/diagnostics/nightconfig/neoforge-1.21.6/absolute-dot-exporter-2026-09-05T15-05-38.343Z/server.log)。两份均第 36 行仍有同一部分世界配置 Correcting，第 44 行 Done，第 51 行 Stopping server。这排除了“绕过读取该配置”造成的假成功。`after/config` 和 `after/smoke-world/serverconfig` 保留写回后文件。

## 为什么绝对 universe 还需要末尾点

实际服务端 Main 字节码保留为 `D/Main-1.21.5-patched.javap.txt`、`D/Main-1.21.6-patched.javap.txt`，来自各自安装的 `neoforge-<loader>-server.jar`。其校验等价于：

```java
if (levelName == null || levelName.isEmpty()
    || new File(universe, levelName).getAbsolutePath()
        .equals(new File(levelName).getAbsolutePath())) {
    // Invalid world directory specified ...
    return;
}
```

在 cwd 为 serverDir、levelName 为 `smoke-world` 时，规范化绝对 universe 使两边恰好都是 `<serverDir>/smoke-world`，触发拒绝。该比较使用字符串而不是目录的规范化身份。默认 `.` 产生的左侧含 `/./`，不相等；但随后把相对路径交给 NightConfig，又触发前述缺陷。

`<serverDir>/.` 保留默认路径的 `/./` 字面差异，通过这道现有校验，同时令后续世界配置路径为绝对路径：

```text
<serverDir>/./smoke-world/serverconfig/neoforge-server.toml
```

它与原世界是同一文件系统位置，不创建任何目录，也没有更换世界名。本次实测证明这两个目标可用；不将这个路径兼容绕过描述为第三方代码已修复。

## 给父的最小 harness 建议

**建议只对本次两个已验证目标，在现有服务端 launch 的 `nogui` 后追加 `['--universe', `${serverDir}/.`]`。** 保留现有 cwd、世界名、两处 loader fixture、exporter 配置和全部 smoke 验收。概念改动如下，本次没有编辑正式脚本：

```js
const universeArgs = ['neoforge-1.21.5', 'neoforge-1.21.6'].includes(target)
  ? ['--universe', `${serverDir}/.`]
  : [];
result.launch = [java, '-Xms256M', '-Xmx2G', ...launch, 'nogui', ...universeArgs];
```

注意不能用 `path.join(serverDir, '.')` 或 `path.resolve(serverDir, '.')` 代替字符串后缀，两者会去掉 `/.`，回到已实测失败的规范化绝对路径。若父计划扩展到其他版本，需逐目标验证，不能由本次两版外推全矩阵。

建议 harness 参数构造测试断言传给 Java 的最终 argv **仍保留 `/.`**，并断言它规范化后指向同一 serverDir。随后仅跑这两个目标完整 installed-server smoke，验收 Done、指标/标签/tick、强制 GC、重载 off/on、stop 与端口清理。原始错误日志和本报告对照证据必须继续保留。

不建议修改 exporter 配置路径、生产代码、matrix 或直接替换 NightConfig。库层面的正式修复应保证临时文件 basename 与 parent 只组合一次，但本次不修改第三方，不声称其他 NightConfig 版本已经修复。

## 清理与范围

[final-integrity.json](../build/diagnostics/nightconfig/final-integrity.json) 是独立结束核验；可重新运行 `node build/diagnostics/nightconfig/verify-integrity.mjs`。

- 两个原始 scratch 输入文件 SHA-256 全部与诊断开始时一致；原 `build/smoke/.../runs` 失败日志和 result 保留，结束时额外记录其哈希。
- 原始 mods 从未移出。空 mods 对照只临时移出诊断副本，finally 已恢复；所有结果 `modsRestored=true`。
- 两个库副本与实际安装的 NightConfig 原库哈希一致，无依赖修改；未创建重复嵌套目录掩盖异常。
- 本组服务端串行运行，任意时刻只有 1 个自行启动的 VM；启动预算 180 秒，Done 后 stop 预算 45 秒，超时/信号仅 kill 自有进程组并等待 close。10 次均未超时、未强杀、无中断，独立核验全部记录 PID 已不存在。
- 1.21.5 game/metrics 为 `127.0.0.1:43409 / 34001`；1.21.6 为 `127.0.0.1:46231 / 36285`。结束独立 TCP 探测均关闭，本组诊断锁均已释放，未干预其他组进程。
- 真实 `run/`、EULA、真实 world/config 没有改动；仅复制 scratch 中已有 EULA，不新增接受声明。
- 仅新增本中文报告和 `build/diagnostics/nightconfig/` 调试材料；不改生产、matrix、`tools/smoke-server.mjs` 或其他 docs，不全矩阵，不 commit/push。

当前已经完成根因定位和可用启动绕过验证。第三方相对路径最小复现仍按预期失败，完整 harness 回归仍待父执行，二者均未被掩盖或宣称完成。
