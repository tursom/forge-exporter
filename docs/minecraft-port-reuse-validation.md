# 2.5.0 端口复用验证

## 范围与结论

本轮只修改 forge-exporter，新增默认关闭的 `prometheus.reuseMinecraftPort`，Prometheus 在可信内网直连后端 Minecraft TCP 端口，不修改 mc-gateway。版本为 `2.5.0`；没有提交、推送或创建 Release，不能把本地开发产物误称已经发布。

最终验证使用生命周期竞态修正后的字节码，记录位于 `build/verification-2.5.0-final/`。此前 `build/verification-2.5.0/` 是首轮结果，保留原始故障，不作为最终安装包的证明。

- 33 个矩阵目标全部完成构建和最终归档校验。
- 31 个目标完成复用模式的全部功能及正常停机验收。
- NeoForge 1.21、1.21.2 完成复用、GC、重载和端口模式切换检查，但仍复现已知 NightConfig 3.8.0 停机阻断，保留 failed，不计入完整通过。
- 6 个目标额外验证默认独立端口模式：Forge 1.16.5、1.20.1，NeoForge 1.20.2、1.21.1、1.21.11、26.2。
- 公共 Java 测试 80 项：核心 29、共享适配器 5、Jetty 14、Netty 32；全部通过。核心与 Netty 的 61 项还在 Java 8 上通过。
- Node 测试 123 项通过，包括启动器、矩阵、世界路径参数，以及新的 Minecraft 协议和端口复用探针。

[最终产物清单](minecraft-port-reuse-artifacts.json) 记录每轮的精确加载器 pin、Java 主版本、SHA-256、GC 前后值及固定 result 路径。每个哈希均与当前安装包、服务端 mods 内文件、证据副本、result 四处核对一致。清单内相对路径以仓库根目录为基准；build 下实服证据是本地忽略文件，不随源码提交。

## 功能验收

复用模式下实际验证：

- 同一端口返回 Prometheus 指标并处理 Minecraft Status/Ping；检测 Pong 的完整 8 字节，不只检查 TCP 能连接。
- Minecraft 握手分片、逐字节 HTTP 方法前缀，指标与公共标签正确；GET 未知路径 404、POST `/metrics` 405。
- 不完整 `G` 与空连接由服务端在首包期限内关闭，不把客户端主动超时当成通过。
- 原配置的独立指标端口未监听；`result.ports.metrics` 与 game 相同，`configuredMetricsPort` 单独留证。
- 强制 GC 前后计数增长；实体指标关闭/恢复后游戏协议继续响应。
- 重载从复用切至独立端口、再切回复用，完全禁用 Prometheus 后再恢复；每一步检查指标端点和 Minecraft Status/Ping。
- 控制台 stop 自然退出 0；正常退出与失败后的强制清理分别记账，全部记录端口最终关闭。

默认模式省略 `--reuse-minecraft-port`，验证独立指标端口、游戏 Status/Ping、GC、标签、重载与正常退出。已发布的 2.4.0 产物及证据未被新版本 JAR 覆盖。

## 修复与回归证据

### HTTP 配额与游戏准入分离

初始实现把待分类和 HTTP 共用 64 个名额，慢 HTTP 填满后会拒绝游戏连接。回归先复现游戏 EOF，再将 HTTP 配额移到确认 HTTP 后申请。真实 Netty loopback 测试保持 64 个慢头部请求，第 65 个游戏握手仍完整回显，额外 HTTP 被拒绝，关闭 exporter 后游戏连接继续通信。

待分类连接不受 HTTP 配额限制，但保留五秒绝对时限及有界签名前缀；不宣称有全服 TCP 总数限制，网络层仍需访问控制。

### HTTP 识别不等于方法授权

初始九种方法白名单会把 `PROPFIND` 等 HTTP 请求回放给游戏处理器。回归先证明 HTTP 字节进入游戏分支，再改为最多 32 字节的非空 RFC tchar token 后跟空格来识别 HTTP。Netty codec 负责后续解析，GET/HEAD 之外返回 405。合法 MC 长度字节 `0x47` 配合 packet id 0 仍完整回放；超长 token 关闭，不落入游戏分支。

### 安装截止时间

初始化时等待 boss EventLoop 的无界 sync 可能挂住游戏重载线程。真实监听器回归将 boss loop 阻塞，旧实现不能按预算返回；改为有界 get 后超时回滚。关闭标记和安装共享本轮锁，迟到任务不得安装失效 handler。外部中断后的回滚测试同样保留。

### 注册前关闭竞态

首轮完整实服中 Forge 1.16.5、1.18 出现 MC channelInactive 的 null channel 异常，功能检查虽继续通过，仍按真实回归调查。

[关闭竞态诊断](minecraft-port-reuse-close-diagnosis.md) 的原版对照及 Java 观察探针确认：重载使旧 run 关闭，新 child 仍在 initializer 或 sniffer handlerAdded 中；同步 close 让旧 MC 没有收到 channelActive 就收到 channelInactive，保存的 channel 字段为 null。原始安装库、模组 JAR 未被观察探针修改，诊断对照并未伪装为修复验收。

生产修复仅将这两个初始化拒绝入口的 close 排队到 EventLoop 后续任务，保留 HTTP/待分类清理，同时让正常注册和 active 传播先完成。增强原有“接纳后注册前关闭”测试，旧实现生命周期顺序断言失败，修复后通过；32 项 Netty 测试全量通过。

父任务另使用 `build/diagnostics/port-close/runner-fixed.mjs` 在两个版本各执行 10,000 次连接与重载交叠，均未观察到 NPE，Status/Ping 正常，stop 退出 0。固定证据目录：

- `build/diagnostics/port-close/runs/2026-09-06T12-37-56.377Z-1.16.5-reuse-overlap-fixed/`
- `build/diagnostics/port-close/runs/2026-09-06T12-37-56.397Z-1.18-reuse-overlap-fixed/`

每轮的 tested.jar 和 testedJarSha256 绑定修复字节，original 子目录仍保留旧故障 JAR，不将二者混用。该复验与最终全矩阵均不加载诊断 Java agent。采样中未再出现不等于证明所有第三方网络修改都兼容。

## 构建与运行库

33 个目标的 AT 编译路径均已实际执行，包含早期 NeoGradle。Forge SRG 字段、现代 NeoForge 官方字段均直访编译通过，不依赖 Mixin 或运行时反射。最终归档确认编译与安装的 AT 内容一致。

Netty 传输由 JDK 17 编译为 Java 8 字节码，核心 Netty 类型始终由游戏提供；为缺少 HTTP 模块的游戏只补充并重定位 HTTP codec，排除 RTSP/SPDY，检查不含原始 `io/netty/` 类。验证覆盖 Netty 4.1 旧系列和 1.21.11/26.x 的 4.2 系列；不把“游戏含 Netty”误认为“包含 HTTP codec”。

最后两处 MetricsTransport 更新只改同样行数的注释。父任务重建 Forge 1.16.5、NeoForge 26.2 后核对产物哈希不变；最终生命周期修复后的全矩阵另进行了完整构建，不依赖这一观察跳过验证。

## 日志与边界

分组报告保留逐目标实际 JDK、完整 Beta pin、构建日志、固定运行证据、端口和 SHA：

- [Forge 12 目标](minecraft-port-reuse-forge-validation.md)
- [NeoForge 早期 10 目标](minecraft-port-reuse-neo-a-validation.md)
- [NeoForge 较新 11 目标](minecraft-port-reuse-neo-b-validation.md)

上游限制没有偷偷修补：NeoForge 1.21/1.21.2 的 NightConfig 停机问题仍在；1.21.5/1.21.6/1.21.7 的绝对世界路径启动要求仍由现有 harness 保留。测试中的 SLF4J NOP、部分 NeoForge 非本平台 kqueue 日志告警如实记录，不宣称日志完全无告警。

只在 scratch 目录启动正式服务端，未修改真实 run/world/config。EULA 只复制用户已有的接受声明。2026-09-06T13:17:53Z 最后独立审计核对 39 轮结果及四份产物哈希、33 个目标锁和全部记录端口，检查均通过；随后扫描进程工作目录，scratch 服务端进程残留为 0。两个受限目标的失败后清理没有计作正常停机。

不覆盖真实认证登录、玩家长期游玩、大型整合包、其它模组改写 pipeline、运行中另建 listener、公网压力或生产存档持久性。实服使用低视距、回环地址、无玩家及 sync-chunk-writes=false；Status/Ping 成功不等于完整 Login。使用方式和网络边界见 [端口复用说明](minecraft-port-reuse.md)。
