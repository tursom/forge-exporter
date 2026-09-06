# Minecraft TCP 端口复用

## 使用方式

`2.5.0` 新增可选配置，默认关闭，不改变已有安装的独立 HTTP 监听方式：

```toml
[prometheus]
enabled = true
reuseMinecraftPort = true
host = "0.0.0.0"
port = 9225
unixSocketPath = ""
```

启用后直接抓取 `http://后端Minecraft地址:游戏端口/metrics`，例如 `http://10.0.0.20:25565/metrics`。游戏端口取自实际监听器，不硬编码 25565；此时不再打开 9225，`prometheus.host` 和 `prometheus.port` 不参与绑定，但仍保留原有值校验。关闭复用恢复原来的 JDK/Jetty 端点。

复用与非空 `unixSocketPath` 互斥，冲突配置明确报错，即使 `enabled=false` 也不接受歧义配置。`enabled=false` 不安装复用处理器；关闭监控不关闭 Minecraft 监听器。模式切换通过现有配置重载生效，不是无缝切换，在途监控请求可能中断；应保留 Prometheus 的正常抓取重试。

## 网络边界

本功能只修改 exporter 的后端专用服务器入口，不修改 mc-gateway。推荐 Prometheus 在可信内网直接抓取后端 MC 地址。mc-gateway 对外提供游戏代理，其 `/metrics` 是网关自己的指标，不会因为开启此配置就自动变成后端 exporter 的指标。

复用后的监听地址完全沿用 Minecraft。`prometheus.host="127.0.0.1"` **不能限制复用端口只在回环可访问**。需要在网络层保证后端仅对网关和监控服务开放；绕过网关直达后端的访问同样可以抓取指标。端点无鉴权，可能包含玩家名称及 UUID，不建议直接公开到公网。

只支持明文 HTTP/1.0、HTTP/1.1 的 GET/HEAD `/metrics`；提供 Prometheus 文本和 gzip。每条 HTTP 连接只处理一次请求并关闭，不支持 keep-alive、WebSocket、HTTP/2、TLS 或 PROXY protocol。其他合法 HTTP 方法返回 405，其他路径返回 404；畸形请求由有界 Netty HTTP codec 拒绝。

## 接入方式

参考 [一个端口，三种分流](https://blog.tursom.cn/posts/go-single-port-multi-protocol/) 中 HTTP 与二进制协议的连接前缀分流方法：

1. 在服务端 Started 事件后读取现有 TCP 父监听器，给 accept pipeline 安装本模组的前置处理器。
2. child 注册时在 Minecraft splitter、legacy ping 和编码处理器之前安装嗅探器。
3. 不消费尚未判定的字节；HTTP method token 后的空格确定 HTTP，非 HTTP token 字节走游戏分支。有效 Minecraft handshake 即使长度字节恰好是 `G`，后续 packet id 0 也会使其进入游戏分支，所有字节完整回放。
4. HTTP 解析与响应放在游戏处理器之前终止；响应从对应 HTTP handler context 出站，不穿过 Minecraft 编码器。保持正常 channelActive/channelInactive 传播，以便游戏维护自身连接生命周期。
5. 关闭只移除本模组的 handler 并清理待分类、HTTP 连接，不关闭父监听器、已识别的游戏连接或游戏 EventLoop。初始化过程中发现本轮已关闭时，也必须排队到注册及 `channelActive` 传播后再关闭 child；否则旧 Minecraft 会在尚未设置连接字段时收到 `channelInactive` 并抛出 NPE。该重载竞态有确定性生命周期回归测试和两个版本的实服连接交叠复验。

本次选择 Access Transformer 而非 Mixin：仅开放监听器 `channels` 列表可见性，不移除 final、不替换列表，不使用运行时反射猜字段。Forge 1.16.5 为 `NetworkSystem.field_151274_e`，后续 Forge 为 `ServerConnectionListener.f_9703_`，NeoForge 用官方名称 `channels`。同一目标编译与最终 JAR 使用同一份 AT，归档检查会核对内容。

此模式限定专用服务器，拒绝集成客户端服务器/单机内存通道。只挂载 Started 或配置重载时已存在的 TCP 监听器；其它模组后续另建的监听器不会自动接管，需重新加载配置。不宣称兼容所有改写网络管线的模组。

## 依赖与资源限制

`transport-netty` 由 JDK 17 编译为 Java 8 字节码，在旧 Netty 4.1.25 API 上编译。Channel、Buffer、EventLoop 始终使用 Minecraft 提供的运行库。部分版本不包含 HTTP codec，因此只内置 `netty-codec-http` 的 HTTP 包并重定位到 exporter 私有命名空间；排除不使用的 RTSP/SPDY。归档检查禁止任何原始 `io/netty/` 类进入安装包，不打包第二套 Netty 核心。

前缀读取有固定字节上限和五秒绝对期限，HTTP 请求头上限 8 KiB、请求体上限 1 KiB，HTTP 整体处理十秒绝对期限。HTTP 分支最多 64 个连接；HTTP 配额不会直接拒绝尚未识别的游戏连接。待分类连接按 Minecraft 原有 accept 行为接纳，并受独立首包期限约束，不能把它理解为全服只有 64 个 TCP 连接。

指标抓取在独立的两个 worker 上执行，队列长度 16，满载拒绝 HTTP 请求，不在游戏线程或 Netty EventLoop 上扫描世界目录。HTTP 连接关闭时取消未执行任务并请求中断运行中任务；无法强制结束不响应中断的文件系统操作。关闭端点不等待游戏 EventLoop 或 worker。安装处理器同样有总时间预算，超时回滚且禁止迟到安装，避免阻塞游戏启动/重载。

## 验证范围

单元测试使用 EmbeddedChannel 和真实 NIO listener，覆盖首包分片、完整 MC 字节回放、HTTP 方法与路径、gzip/HEAD、畸形及超大请求、绝对超时、工作队列、配额隔离、关闭竞态、回滚和模式重启。

实服工具新增：

```sh
node tools/smoke-server.mjs --target forge-1.20.1 \
  --reuse-minecraft-port --force-gc --eula-file run/eula.txt
```

除了原有指标、公共标签、GC、实体指标重载和正常停机检查，还验证同端口 Status/Ping、碎片握手、逐字节 HTTP 方法前缀、404/405、空连接/不完整首包超时、独立指标端口未监听，以及复用/独立/完全禁用/恢复的动态切换。

Status/Ping 只是服务列表协议，不是认证登录或真实玩家游玩。新版 `Done` 可能早于初始状态对象构造，测试对初始状态就绪做有界等待，不放宽帧及 Pong 校验。历史 2.4.0 的上游 NightConfig 停机和路径限制仍需保留，不能用旧版本报告代替本次新产物的证据。
