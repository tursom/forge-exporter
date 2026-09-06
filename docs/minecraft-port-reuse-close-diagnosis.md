# Minecraft 端口复用关闭时序诊断

## 结论

2026-09-06，基于持久化诊断结果，重新核对前 14 个 `result.json`、目标日志及后续探针证据。没有把候选判断直接当成结论。

> 最终状态：下述缺陷已由初始化后排队关闭修复，两个旧版本各 10,000 次交叠连接复验未再观察到异常，并重新完成全矩阵验证。见 [最终验证报告](minecraft-port-reuse-validation.md)。本文保留修复前的归因证据，不将后续修复验收冒称为本次观察实验。

**原验证 JAR 存在已复现、已定位的生命周期缺陷：exporter 在 child 注册初始化过程中同步 close，使 MC 收到 channelInactive 却从未收到 channelActive，MC 自己保存的 channel 字段仍为 null。** 不是仅凭源码猜测，也不是所有模式共有的快速断连噪声。

已确认两个实际关闭入口，行号均指原验证 JAR 的行号表，而非可能并发变化的当前源码：

- `MinecraftPortMetricsEndpoint$ParentHandler$1.initChannel:249`：旧 run 已 closed，直接 `channel.close()`。
- `MinecraftPortMetricsEndpoint$Sniffer.handlerAdded:481`：`run.track(connection)` 被关闭状态拒绝，直接 `ctx.close()`。initializer 检查通过后、track 之前发生重载即可命中。

本次最多 4 轮追加实验实际用了 **4 个服务端 JVM**，两批并行；分别得到 **17、16、34、16 次真实 NPE**。83 次均有同 channel 的关闭栈与 `MC_INACTIVE_WITHOUT_ACTIVE mcField=null closeRecorded=true` 配对，其中 initializer 81 次，track 拒绝 2 次。没有修改生产代码、loader JAR 或已验证 smoke，没有提交、推送或重跑父任务全矩阵。

**边界：复现根因已经确认；原全矩阵的两个历史单次事件没有 close/active 探针，不能追溯证明每个事件的具体调用分支。** 原 1.16.5 的带 Sniffer 栈与本次 track 拒绝红例一致，原 1.18 的无 Sniffer 栈与 initializer 红例一致，且原日志都在重载附近出现。这是强一致性证据，不是历史 channel ID 的直接关联。本报告不声称已完成修复验收。

## 原始证据与运行环境

| 版本 | Forge / Java / Netty | 原全矩阵日志 | 原目标 NPE |
| --- | --- | --- | ---: |
| 1.16.5 | 36.2.42 / OpenJDK 8 / 4.1.25.Final | [11-40-01.227Z/server.log](../build/smoke/forge-1.16.5/runs/2026-09-06T11-40-01.227Z/server.log)，51 行起 | 1 |
| 1.18 | 38.0.17 / OpenJDK 17 / 4.1.68.Final | [11-43-53.569Z/server.log](../build/smoke/forge-1.18/runs/2026-09-06T11-43-53.569Z/server.log)，76 行起 | 1 |

所有 18 个诊断运行日志均确认 `Using epoll channel type`，不是推测使用 native epoll。只在回环地址及 diagnostics 下复制的服务器启动，没有访问真实服务器。1.16.5 Netty 来自 `minecraft_server.1.16.5.jar`，其 `META-INF/io.netty.versions.properties` 确认 4.1.25.Final。

追加 4 轮装载的 exporter 与原全矩阵证据 JAR 的 SHA-256 逐一一致：

```text
1.16.5 04617e7ef140ce90a0c1d78306660f64bccd4878b01e5ebc151f906752605742
1.18   02539c2885ef51ee34a81e749b66a24155521dc0d4ecf094e32f8662f48ae768
```

## 已完成的 14 个对照

每格链接指向固定运行的 `result.json`。数字为目标 MC `channelInactive` 异常栈数量，不统计一般 HTTP 协议错误。empty 表示空 mods；dedicated 表示原 exporter JAR 保留但关闭端口复用；reuse 表示原 JAR 开启复用。

| 套件 / 模式 | 1.16.5 NPE | 1.18 NPE |
| --- | ---: | ---: |
| standard / reuse | [0](../build/diagnostics/port-close/runs/2026-09-06T12-16-57.310Z-1.16.5-reuse-standard/result.json) | [0](../build/diagnostics/port-close/runs/2026-09-06T12-16-57.313Z-1.18-reuse-standard/result.json) |
| standard / empty | [0](../build/diagnostics/port-close/runs/2026-09-06T12-18-26.893Z-1.16.5-empty-standard/result.json) | [0](../build/diagnostics/port-close/runs/2026-09-06T12-18-26.893Z-1.18-empty-standard/result.json) |
| standard / dedicated | [0](../build/diagnostics/port-close/runs/2026-09-06T12-19-52.836Z-1.16.5-dedicated-standard/result.json) | [0](../build/diagnostics/port-close/runs/2026-09-06T12-19-52.841Z-1.18-dedicated-standard/result.json) |
| reload / reuse | [2](../build/diagnostics/port-close/runs/2026-09-06T12-22-08.401Z-1.16.5-reuse-reload/result.json) | [9](../build/diagnostics/port-close/runs/2026-09-06T12-22-08.406Z-1.18-reuse-reload/result.json) |
| overlap / reuse | [2](../build/diagnostics/port-close/runs/2026-09-06T12-24-42.457Z-1.16.5-reuse-overlap/result.json) | [7](../build/diagnostics/port-close/runs/2026-09-06T12-24-42.470Z-1.18-reuse-overlap/result.json) |
| overlap / dedicated | [0](../build/diagnostics/port-close/runs/2026-09-06T12-25-57.791Z-1.16.5-dedicated-overlap/result.json) | [0](../build/diagnostics/port-close/runs/2026-09-06T12-25-57.790Z-1.18-dedicated-overlap/result.json) |
| overlap / empty | [0](../build/diagnostics/port-close/runs/2026-09-06T12-27-41.538Z-1.16.5-empty-overlap/result.json) | [0](../build/diagnostics/port-close/runs/2026-09-06T12-27-41.544Z-1.18-empty-overlap/result.json) |

- standard 包含完整 GET/POST 各 10 次、G/空连接等待各 20 次、空连接 destroy 顺序 500 次和并发 2000 次、reset 500 次、end 200 次、G/完整 HTTP 后立即 destroy 各 200 次。没有配置重载。
- overlap 为 10 次 entities 配置切换，每次与 1000 个空连接立即 destroy 交叠，总计 10000 次；每批最多 25 并发。empty 下仍修改同一 TOML，但没有 exporter 来响应重载。
- reload 先跑 3 次原 harness 的分片 MC、HTTP、G/空等待、配置重载，再跑上述 10000 次交叠。其所有目标 NPE 都在 overlap 阶段，不在前面的原 harness 顺序输入。
- empty/dedicated 的 G/空连接等待可能到客户端 6500ms 截止；这些只是未观察到目标 NPE 的负对照，不能冒充 exporter 主动超时关闭验收。
- 14 个运行均完成输入、正常 stop/exit 0、原 smoke 哈希不变。共 20 次目标异常，全在 reuse 重载交叠中；有限负样本不证明其他模式永不发生同类错误。

## 追加四轮

[runner.mjs](../build/diagnostics/port-close/runner.mjs) 只在 diagnostics 中复制服务器，保留原证据 JAR；全程 watchdog 为 285 秒，外层每次 bash 为 300 秒，finally 先 stop、必要时清理独立进程组。本次四轮均自然退出，无强杀、超时或中断。

| 轮 | 版本 / 套件 | 真实 NPE | initializer / track | JVM 秒 | 固定证据 |
| --- | --- | ---: | --- | ---: | --- |
| 1 | 1.16.5 reuse overlap + agent | 17 | 17 / 0 | 52.010 | [12-34-45.968Z](../build/diagnostics/port-close/runs/2026-09-06T12-34-45.968Z-1.16.5-reuse-overlap/trace-analysis.json) |
| 2 | 1.18 reuse overlap + agent | 16 | 16 / 0 | 57.434 | [12-34-45.978Z](../build/diagnostics/port-close/runs/2026-09-06T12-34-45.978Z-1.18-reuse-overlap/trace-analysis.json) |
| 3 | 1.16.5 reuse focused + agent | 34 | 33 / 1 | 77.961 | [12-37-16.104Z](../build/diagnostics/port-close/runs/2026-09-06T12-37-16.104Z-1.16.5-reuse-focused/trace-analysis.json) |
| 4 | 1.18 reuse focused + agent | 16 | 15 / 1 | 81.447 | [12-37-16.109Z](../build/diagnostics/port-close/runs/2026-09-06T12-37-16.109Z-1.18-reuse-focused/trace-analysis.json) |

agent 只向 Netty `AbstractUnsafe.close(ChannelPromise)`、MC `channelActive/channelInactive` 方法入口插入观察调用，不替换分支/返回值，不写 MC 字段，不修改磁盘 loader/game/exporter JAR。ASM 隔离加载，Hook 在 bootstrap 中；四轮都确认两类目标 transform 且 `PROBE_ERROR=0`。日志和反射有时序扰动，因此不能用其异常率估计生产发生率；不带 agent 的 4 个 reuse 红例已经证明缺陷不由 agent 创造。

**计数更正：** 第 1 轮原 `result.npe=34` 把 agent 的 17 条两空格缩进观察栈误算成异常；真实 Java 异常栈为 17 条 tab 缩进。保留原日志、events 和 result，不覆盖历史计数。第 2 轮 Java 17 观察栈带模块前缀，未被原正则误算。第 3/4 轮开始使用锚定 `^\tat net.minecraft.network.(NetworkManager|Connection).channelInactive(` 的计数；[analysis.json](../build/diagnostics/port-close/analysis.json) 和各 `trace-analysis.json` 提供全部重算结果。

### 慢头与超时对照

focused 在重载前，每版本分别运行下面输入。全部通过真实 server EOF 结束，`deadline=0, bytes=0, errors=0`；所有目标 NPE 均为 0。

| 输入 | 每版本次数 | 1.16.5 关闭 ms | 1.18 关闭 ms | agent 关闭入口 |
| --- | ---: | --- | --- | --- |
| `G` | 20 | 5010.34 至 5027.25 | 5013.59 至 5021.42 | classification timer :484 |
| 空连接不发送数据 | 20 | 5005.90 至 5008.12 | 5006.37 至 5018.41 | classification timer :484 |
| `GET /metrics HTTP/1.1\r\nHost:`，不补完头部 | 20 | 10014.44 至 10031.89 | 10040.77 至 10072.72 | HTTP timer :487 |
| 空连接立即 client destroy，无重载 | 500 | 客户端立即关闭 | 客户端立即关闭 | 无目标异常 |

两版本的 40 次 classification close 和 20 次 HTTP close，agent 均观察到 `mcActiveSeen=true`。其后各 10000 次重载交叠才产生红例。

原 smoke 的 `assertIdleConnectionClosed` 给客户端 8000ms 期限，5s 是 exporter 的首包期限；分片 HTTP 的客户端期限是 5000ms，exporter HTTP 总期限是 10000ms。原日志出现 `ByteToMessageDecoder.channelInputClosed` **不等价于 decodeLast 引发了异常**：反汇编显示该函数在解码/释放 cumulation 后还会传播 inactive；目标异常实际在 MC disconnect 解引用自己的 channel 字段时发生。无任何数据的 overlap 已能复现，因此残余 HTTP 字节不是该已证实机制的必要条件。没有观测每个 decodeLast 的缓冲值，不能泛化为所有关闭解码路径都无风险。

## 具体时序与红例

原 JAR 与 runtime 库的只读 `javap -p -c -l` 输出保留在 diagnostics 的 `bytecode-*.txt`，[bytecode-index.json](../build/diagnostics/port-close/bytecode-index.json) 绑定路径及哈希。MC 的 SRG 文件行号可能与 Forge 运行时转换后的栈行号不同，方法/字段/指令语义相符；运行时字段值以 agent 直接观测为准。

1. boss accept 把捕获旧 run 的 exporter initializer 放入 child pipeline，交给 Netty 注册。
2. 配置重载关闭旧 run。原 `Run.close` 设置 closed，并移除 parent handler，但已接纳 child 中的 initializer 仍可能尚未执行。
3. Netty 4.1 `register0` 先 doRegister、标记 registered，再调用 `invokeHandlerAddedIfNeeded`，之后才 fireRegistered 并在 `isActive()` 为 true 时 fireActive。
4. exporter initializer 或其添加的 Sniffer 在第 3 步 handlerAdded 阶段同步 close。观测时 socketActive/registered 都为 true，但 MC active 尚未进入。
5. close 记住 socket 曾 active，关闭 socket 并排队 inactive/deregister；register0 继续时 `isActive()` 已 false，跳过 fireActive。
6. 排队任务向 MC 传播 inactive。`field_150746_k`（1.16.5）或 `f_129468_`（1.18）原本在 MC channelActive 内赋值，现在仍为 null。channelInactive 调 disconnect，后者 `channel.isOpen()` 抛 NPE；exceptionCaught 再读同一字段，又产生日志里的二次异常告警。

具备直接 channel 关联的样例：

- 1.16.5 initializer：第 1 轮 [server.log](../build/diagnostics/port-close/runs/2026-09-06T12-34-45.968Z-1.16.5-reuse-overlap/server.log) 100 行，`0x637ff296`，关闭栈 :249；190 行同 ID inactive，`mcField=null`。
- 1.18 initializer：第 2 轮 [server.log](../build/diagnostics/port-close/runs/2026-09-06T12-34-45.978Z-1.18-reuse-overlap/server.log) 246 行，`0xb3d80d76`，关闭栈 :249；419 行同 ID inactive。
- 1.16.5 track 拒绝：第 3 轮 [server.log](../build/diagnostics/port-close/runs/2026-09-06T12-37-16.104Z-1.16.5-reuse-focused/server.log) 2842 行，`0xf780c5e1`；2850 行 `Sniffer.handlerAdded:481`，2871 行同 ID inactive。该红例异常传播经过 Sniffer，与原 1.16.5 栈形一致。
- 1.18 track 拒绝：第 4 轮 [server.log](../build/diagnostics/port-close/runs/2026-09-06T12-37-16.109Z-1.18-reuse-focused/server.log) 1360 行，`0xe27c0333`；1368 行 `Sniffer.handlerAdded:481`，1434 行同 ID inactive。

第 1/2 轮 agent 还把已经 inactive 后再次清理的 `registered=false/socketActive=false` 连接记作 PRE_ACTIVE_CLOSE，因为其 active 标记已移除。它们没有后续 missing-active 配对，**不属于罪魁证据**。第 3/4 轮过滤这些已关闭连接，且记录 `mcActiveSeen`；正常激活后由 `Run.close:223` 关闭的样本也没有目标异常。不能把每条 exporter close 日志都视作缺陷。

可重跑的红例命令，工作目录 `/root/dev/mc`：

```bash
node forge-exporter/build/diagnostics/port-close/build-agent.mjs
PORT_CLOSE_AGENT=1 node forge-exporter/build/diagnostics/port-close/runner.mjs 1.16.5 reuse focused
PORT_CLOSE_AGENT=1 node forge-exporter/build/diagnostics/port-close/runner.mjs 1.18 reuse focused
```

上述 focused 命令已实际运行，分别输出 `status=reproduced, npe=34/16, graceful=true, sourceUnchanged=true`，退出码 1 表示观察到目标 NPE，不是启动失败。去掉 agent 的 `reuse overlap` 也已有两版本红例 2/7。它们是有重复证据的概率性实服复现，不是每次必红的确定性单元测试。此处仅给出命令，没有超出四轮再次运行。

## 处理边界

- 应修正两个关闭入口与注册/active 的先后关系，而不是吞 MC NPE、给 MC 私有字段补值或替换 loader 库。延迟到注册/active 传播后执行关闭是可验证方向，本诊断没有应用或验收补丁。
- 正确回归应包含真实注册生命周期、旧 run 初始化及 track 拒绝两个竞态，检查 MC handler 在 inactive 时已有 channel，并兼顾 HTTP 不漏入 MC、超时及重载清理。单用已激活的 EmbeddedChannel 不能覆盖注册前添加 handler 的同类时序。
- 此处只证明指定原 JAR、两版 Forge、Linux epoll 环境；不推定其他矩阵版本必然有/没有此问题，不声称玩家完整登录覆盖。
- 父任务已经完成的构建、运行及 Java/Node 检查不在本次重测范围。它们的功能 pass 不抵消此异常；本诊断完成不等于原 JAR 零风险交付。

## 清理与文件保护

最终只读审计为 [audit.json](../build/diagnostics/port-close/audit.json)，2026-09-06T12:41:21.976Z。下表 18 个 PID 和对应进程组均为 ESRCH，36 个端口均明确 ECONNREFUSED。均正常 stop/exit 0；本次四个 JVM 运行均小于 82 秒。

| 运行时间 UTC / 版本 / 模式 | PID | game / metrics 端口 | PID、进程组、端口 |
| --- | ---: | --- | --- |
| 12:16:57 / 1.16.5 reuse standard | 1267880 | 33335 / 34711 | 无残留 |
| 12:16:57 / 1.18 reuse standard | 1267767 | 45141 / 40921 | 无残留 |
| 12:18:26 / 1.16.5 empty standard | 1270533 | 39161 / 35397 | 无残留 |
| 12:18:26 / 1.18 empty standard | 1270594 | 39531 / 40717 | 无残留 |
| 12:19:52 / 1.16.5 dedicated standard | 1272879 | 36325 / 40869 | 无残留 |
| 12:19:52 / 1.18 dedicated standard | 1272936 | 42417 / 37799 | 无残留 |
| 12:22:08 / 1.16.5 reuse reload | 1277092 | 34285 / 43727 | 无残留 |
| 12:22:08 / 1.18 reuse reload | 1277104 | 41409 / 35019 | 无残留 |
| 12:24:42 / 1.16.5 reuse overlap | 1280548 | 37681 / 37473 | 无残留 |
| 12:24:42 / 1.18 reuse overlap | 1280560 | 35119 / 37725 | 无残留 |
| 12:25:57 / 1.16.5 dedicated overlap | 1281737 | 39817 / 33145 | 无残留 |
| 12:25:57 / 1.18 dedicated overlap | 1281759 | 43225 / 40539 | 无残留 |
| 12:27:41 / 1.16.5 empty overlap | 1283414 | 43871 / 37891 | 无残留 |
| 12:27:41 / 1.18 empty overlap | 1283441 | 39631 / 44285 | 无残留 |
| 12:34:45 / 1.16.5 reuse overlap agent | 1291388 | 45275 / 35001 | 无残留 |
| 12:34:45 / 1.18 reuse overlap agent | 1291410 | 43917 / 42649 | 无残留 |
| 12:37:16 / 1.16.5 reuse focused agent | 1294443 | 44129 / 36687 | 无残留 |
| 12:37:16 / 1.18 reuse focused agent | 1294465 | 39189 / 40647 | 无残留 |

原 `build/smoke/forge-1.16.5` 全树 252 个文件、`forge-1.18` 全树 176 个文件的 SHA-256/路径清单，与前 child 第一轮的 `source-before.json` 完全一致，含原日志、结果、JAR、库、配置及世界；未搜索世界文件内容。清单整体 SHA-256：

```text
1.16.5 85549a2a9d60b092badbce8b9fe033add9eafb32ba246b7a582c5fbc12687866
1.18   38003d463803bb8731192ec773bd2990849f03a9cd777521d3754e979cdb2e0b
smoke-server.mjs 6bdcafb6b28b6438bcaf2cc7b3a6c7d5acbd4561db016af9de51cf500156bd33
```

**并发变更说明：** 本会话只写 diagnostics 和本报告，但开始时记录的 91 个仓库文件中，`transport-netty/src/main/java/live/noumifuurinn/exporter/MinecraftPortMetricsEndpoint.java` 被其他工作并发修改（哈希 `813d5783...` 变为 `5d927263...`，审计保存完整值）。还出现两个 `12-37-56.*-reuse-overlap-fixed` 运行，本会话未启动、未修改、未纳入实验或验收。未回退他人修改。故 `audit.scopeUnchanged=false`、`audit.clean=false` 如实保留，不伪装整个工作区未变；**资源检查 `resourcesClean=true`，两棵原 smoke 树和原 smoke 工具哈希均未变**。结论只绑定上述旧 JAR，不替其他会话的新补丁背书。
