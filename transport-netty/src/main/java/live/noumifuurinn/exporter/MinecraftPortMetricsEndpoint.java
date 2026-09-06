package live.noumifuurinn.exporter;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.TooLongFrameException;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMessage;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.util.ReferenceCountUtil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.zip.GZIPOutputStream;

/**
 * 在 Minecraft 已有监听端口上分流明文 HTTP，不绑定地址、不拥有游戏的任何 eventloop。
 * 平台通过公开 accessor 取得 parent listening channels；本模块不探测私有字段或管线名称。
 * enabled 由 ExporterRuntime 决定，host/port 在复用模式下不使用，只拒绝 Unix socket 配置。
 *
 * <p>已识别 HTTP 最多保留 64 个连接；待分类连接只跟踪清理，受五秒绝对时限和
 * 32 字节方法签名上限约束，不占 HTTP 名额。这里不限制全连接总数，避免重新限制 MC accept；
 * 公网部署仍需外部访问控制。HTTP 完整处理十秒，不支持 keep-alive、Upgrade、H2 或 TLS。
 * 采集只允许读取已发布快照，可执行文件 I/O，但不能等待游戏线程；两个有界 worker
 * 只能请求中断回调，无法强制终止忽略中断的任意用户代码。
 */
public final class MinecraftPortMetricsEndpoint implements MetricsEndpoint {
    private final List<Channel> parents;
    private final long classificationMillis;
    private final long httpMillis;
    private final int httpConnectionLimit;
    private Run current;

    /** 当前服务端的全部 parent listening channels；复制列表，但绝不取得 channel 所有权。 */
    public MinecraftPortMetricsEndpoint(List<Channel> parents) {
        this(parents, 5000, 10000, 64);
    }

    // 包内仅开放时限及 HTTP 连接限额，EmbeddedChannel 测试无需等待生产的五秒/十秒。
    MinecraftPortMetricsEndpoint(List<Channel> parents, long classificationMillis, long httpMillis,
                                 int httpConnectionLimit) {
        this.parents = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(parents, "parents")));
        for (Channel parent : this.parents) {
            Objects.requireNonNull(parent, "parent");
        }
        if (classificationMillis <= 0 || httpMillis <= 0 || httpConnectionLimit <= 0) {
            throw new IllegalArgumentException("Timeouts and HTTP connection limit must be positive");
        }
        this.classificationMillis = classificationMillis;
        this.httpMillis = httpMillis;
        this.httpConnectionLimit = httpConnectionLimit;
    }

    /** 安装完成后才返回；部分 parent 失败时回滚本轮所有资源，允许随后重新 start。 */
    @Override
    public synchronized void start(ExporterSettings settings, Supplier<String> scrape) throws Exception {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(scrape, "scrape");
        if (current != null) {
            return;
        }
        if (!settings.getUnixSocketPath().isEmpty()) {
            throw new UnsupportedOperationException("Minecraft port reuse does not support Unix sockets");
        }
        if (parents.isEmpty()) {
            throw new IllegalArgumentException("No Minecraft listening channels");
        }
        Run run = new Run(classificationMillis, httpMillis, httpConnectionLimit, scrape);
        current = run;
        // 使用与首包等待一致的有界预算；第三方阻塞 boss loop 时不能挂死游戏重载线程。
        long installDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(classificationMillis);
        try {
            for (Channel parent : parents) {
                ParentHandler handler = new ParentHandler(run);
                run.parents.add(new ParentRegistration(parent, handler));
                Runnable install = () -> {
                    synchronized (run) {
                        // start 等待 eventloop 时可能被中断；回滚后迟到的安装必须变为空操作。
                        // 检查和 addFirst 共用本轮关闭锁，避免检查后、安装前 close 的另一竞态。
                        if (run.closed) {
                            return;
                        }
                        if (!parent.isActive() || !parent.isRegistered()) {
                            throw new IllegalStateException("Minecraft listening channel is not active");
                        }
                        parent.pipeline().addFirst(handler);
                    }
                };
                if (!parent.isRegistered()) {
                    throw new IllegalStateException("Minecraft listening channel is not registered");
                }
                if (parent.eventLoop().inEventLoop()) {
                    install.run();
                } else {
                    parent.eventLoop().submit(install).get(
                            Math.max(1L, installDeadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                }
            }
        } catch (Exception | Error failure) {
            current = null;
            run.close();
            throw failure;
        }
    }

    /**
     * 只提交清理，不 join eventloop 或 worker，避免游戏线程与快照采集互等。
     * 已判为游戏的连接不在资源集合中；清理任务还会再次检查分类，覆盖与 close 的竞态。
     */
    @Override
    public synchronized void close() {
        Run run = current;
        current = null;
        if (run != null) {
            run.close();
        }
    }

    private static final class ParentRegistration {
        final Channel channel;
        final ParentHandler handler;

        ParentRegistration(Channel channel, ParentHandler handler) {
            this.channel = channel;
            this.handler = handler;
        }
    }

    private static final class Run {
        final List<ParentRegistration> parents = new ArrayList<>();
        final ConcurrentHashMap<Channel, Connection> connections = new ConcurrentHashMap<>();
        final long classificationMillis;
        final long httpMillis;
        final int httpLimit;
        int httpConnections;
        final Supplier<String> scrape;
        final ThreadPoolExecutor workers;
        volatile boolean closed;

        Run(long classificationMillis, long httpMillis, int httpLimit, Supplier<String> scrape) {
            this.classificationMillis = classificationMillis;
            this.httpMillis = httpMillis;
            this.httpLimit = httpLimit;
            this.scrape = scrape;
            workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(16), task -> {
                        Thread thread = new Thread(task, "exporter-netty-scrape");
                        thread.setDaemon(true);
                        return thread;
                    }, new ThreadPoolExecutor.AbortPolicy());
        }

        synchronized boolean track(Connection connection) {
            if (closed) {
                return false;
            }
            connections.put(connection.channel, connection);
            return true;
        }

        synchronized boolean acquireHttp(Connection connection) {
            if (closed || httpConnections >= httpLimit) {
                return false;
            }
            connection.http = true;
            httpConnections++;
            return true;
        }

        synchronized void release(Connection connection) {
            connections.remove(connection.channel, connection);
            if (connection.http) {
                connection.http = false;
                httpConnections--;
            }
        }

        void close() {
            List<Connection> snapshot;
            synchronized (this) {
                closed = true;
                snapshot = new ArrayList<>(connections.values());
            }
            for (Runnable task : workers.shutdownNow()) {
                ((FutureTask<?>) task).cancel(false);
            }
            for (ParentRegistration parent : parents) {
                // 按 handler 实例删除，既不猜名称，也不覆盖其他模组的 handler。
                if (parent.channel.pipeline().context(parent.handler) != null) {
                    parent.channel.pipeline().remove(parent.handler);
                }
            }
            for (Connection connection : snapshot) {
                connection.channel.eventLoop().execute(() -> {
                    if (!connection.game) {
                        connection.channel.close();
                    }
                });
            }
        }
    }

    private static final class ParentHandler extends ChannelInboundHandlerAdapter {
        final Run run;

        ParentHandler(Run run) {
            this.run = run;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) {
            if (!run.closed && message instanceof Channel) {
                Channel child = (Channel) message;
                // 在 ServerBootstrapAcceptor 为 child 注册之前加 initializer。
                // init 时 addFirst，使嗅探位于 vanilla splitter/native framing 之前。
                child.pipeline().addLast(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel channel) {
                        if (run.closed) {
                            // accept 与 child 注册分属不同 eventloop；关闭期间已接纳的 child
                            // 不能跳过嗅探后把 HTTP 当成游戏数据，注册完成后即释放它。
                            // 不能在 initializer 内同步 close：旧 MC 的 channelInactive 假设
                            // channelActive 已设置连接字段。排队到本轮注册/active 传播后再关闭。
                            channel.eventLoop().execute(() -> channel.close());
                        } else {
                            channel.pipeline().addFirst(new Sniffer(new Connection(run, channel)));
                        }
                    }
                });
            }
            ctx.fireChannelRead(message);
        }
    }

    private static final class Connection {
        final Run run;
        final Channel channel;
        ScheduledFuture<?> classificationTimeout;
        ScheduledFuture<?> httpTimeout;
        FutureTask<Void> task;
        boolean game;
        boolean http;

        Connection(Run run, Channel channel) {
            this.run = run;
            this.channel = channel;
        }

        void release() {
            if (classificationTimeout != null) {
                classificationTimeout.cancel(false);
            }
            if (httpTimeout != null) {
                httpTimeout.cancel(false);
            }
            if (task != null) {
                task.cancel(true);
                // FutureTask.cancel 不会自动从 ThreadPoolExecutor 的队列中移除。
                run.workers.remove(task);
            }
            run.release(this);
        }
    }

    /**
     * Netty 负责 HTTP 解析与聚合；请求行 4K、请求头 8K、正文最多 1K。
     * 同一连接只聚合第一个请求，连已在同一 ByteBuf 内解码的流水线请求也丢弃。
     */
    private static final class BoundedRequestAggregator extends HttpObjectAggregator {
        boolean finished;

        BoundedRequestAggregator() {
            super(1024, true);
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
            if (finished) {
                ReferenceCountUtil.release(message);
                return;
            }
            if (message instanceof LastHttpContent) {
                finished = true;
            }
            super.channelRead(ctx, message);
        }

        @Override
        protected void handleOversizedMessage(ChannelHandlerContext ctx, HttpMessage oversized) {
            finished = true;
            respond(ctx, HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, new byte[0], false, false);
        }
    }

    private static final class RequestHandler extends ChannelInboundHandlerAdapter {
        final Connection connection;
        boolean handled;

        RequestHandler(Connection connection) {
            this.connection = connection;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object message) {
            try {
                if (handled || !(message instanceof FullHttpRequest)) {
                    return;
                }
                handled = true;
                ctx.channel().config().setAutoRead(false);
                FullHttpRequest request = (FullHttpRequest) message;
                boolean head = HttpMethod.HEAD.equals(request.method());
                if (!request.decoderResult().isSuccess()) {
                    HttpResponseStatus status = request.decoderResult().cause() instanceof TooLongFrameException
                            ? HttpResponseStatus.REQUEST_HEADER_FIELDS_TOO_LARGE : HttpResponseStatus.BAD_REQUEST;
                    respond(ctx, status, new byte[0], head, false);
                } else if (request.headers().contains(HttpHeaderNames.UPGRADE)) {
                    respond(ctx, HttpResponseStatus.BAD_REQUEST, new byte[0], head, false);
                } else if (!HttpMethod.GET.equals(request.method()) && !head) {
                    respond(ctx, HttpResponseStatus.METHOD_NOT_ALLOWED, new byte[0], false, false);
                } else if (!"/metrics".equals(new QueryStringDecoder(request.uri()).path())) {
                    respond(ctx, HttpResponseStatus.NOT_FOUND, new byte[0], head, false);
                } else {
                    submit(ctx, head, acceptsGzip(request.headers().get(HttpHeaderNames.ACCEPT_ENCODING)));
                }
            } catch (RuntimeException failure) {
                respond(ctx, HttpResponseStatus.BAD_REQUEST, new byte[0], false, false);
            } finally {
                ReferenceCountUtil.release(message);
            }
        }

        private void submit(ChannelHandlerContext ctx, boolean head, boolean gzip) {
            // 唯一执行 scrape 的位置是专属 worker；不能由拒绝策略退回调用方线程。
            FutureTask<Void> task = new FutureTask<>(() -> {
                byte[] body;
                HttpResponseStatus status;
                boolean compressed = false;
                try {
                    body = connection.run.scrape.get().getBytes(StandardCharsets.UTF_8);
                    if (gzip) {
                        body = gzip(body);
                        compressed = true;
                    }
                    status = HttpResponseStatus.OK;
                } catch (Throwable failure) {
                    body = new byte[0];
                    status = HttpResponseStatus.INTERNAL_SERVER_ERROR;
                }
                final byte[] responseBody = body;
                final HttpResponseStatus responseStatus = status;
                final boolean responseCompressed = compressed;
                if (!connection.run.closed && !Thread.currentThread().isInterrupted()) {
                    try {
                        ctx.executor().execute(() -> {
                            if (!connection.run.closed && ctx.channel().isActive()) {
                                respond(ctx, responseStatus, responseBody, head, responseCompressed);
                            }
                        });
                    } catch (RejectedExecutionException ignored) {
                        // MC 已停止自己的 eventloop 时，不能由 worker 接管它或创建替代线程。
                    }
                }
                return null;
            });
            connection.task = task;
            try {
                connection.run.workers.execute(task);
            } catch (RejectedExecutionException full) {
                task.cancel(false);
                respond(ctx, HttpResponseStatus.SERVICE_UNAVAILABLE, new byte[0], head, false);
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            connection.release();
            // 生命周期事件仍送给 vanilla/mod handler，但 HTTP 数据消息到这里即终止。
            ctx.fireChannelInactive();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            ctx.close();
        }
    }

    private static void respond(ChannelHandlerContext ctx, HttpResponseStatus status, byte[] body,
                                boolean head, boolean gzip) {
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status,
                head ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(body));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; version=0.0.4; charset=utf-8");
        response.headers().setInt(HttpHeaderNames.CONTENT_LENGTH, body.length);
        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
        response.headers().set(HttpHeaderNames.VARY, HttpHeaderNames.ACCEPT_ENCODING);
        if (gzip) {
            response.headers().set(HttpHeaderNames.CONTENT_ENCODING, HttpHeaderValues.GZIP);
        }
        if (status.equals(HttpResponseStatus.METHOD_NOT_ALLOWED)) {
            response.headers().set(HttpHeaderNames.ALLOW, "GET, HEAD");
        }
        // 从 HTTP handler 的上下文出站，只经过前面的 HTTP codec，不经过后面的 MC encoder。
        ctx.writeAndFlush(response).addListener(io.netty.channel.ChannelFutureListener.CLOSE);
    }

    private static byte[] gzip(byte[] body) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(body);
        }
        return output.toByteArray();
    }

    private static boolean acceptsGzip(String header) {
        if (header == null) {
            return false;
        }
        boolean wildcard = false;
        for (String item : header.split(",")) {
            String[] parts = item.trim().split(";");
            boolean allowed = true;
            for (int i = 1; i < parts.length; i++) {
                String parameter = parts[i].trim();
                if (parameter.startsWith("q=")) {
                    try {
                        double q = Double.parseDouble(parameter.substring(2));
                        allowed = q > 0 && q <= 1;
                    } catch (NumberFormatException invalid) {
                        allowed = false;
                    }
                }
            }
            if ("gzip".equalsIgnoreCase(parts[0])) {
                return allowed;
            }
            if ("*".equals(parts[0])) {
                wildcard = allowed;
            }
        }
        return wildcard;
    }

    private static final class Sniffer extends ByteToMessageDecoder {
        private static final int MAX_METHOD_BYTES = 32;
        final Connection connection;
        int methodBytes;
        boolean rejected;

        Sniffer(Connection connection) {
            this.connection = connection;
        }

        @Override
        public void handlerAdded(ChannelHandlerContext ctx) {
            if (!connection.run.track(connection)) {
                // handlerAdded 仍可能处于 child 初始化中，沿用延迟关闭的生命周期顺序。
                ctx.executor().execute(() -> ctx.close());
                return;
            }
            connection.classificationTimeout = ctx.executor().schedule(() -> { ctx.close(); },
                    connection.run.classificationMillis, TimeUnit.MILLISECONDS);
            // 绝对时限从接纳 child 起算，覆盖慢请求头、排队、采集和响应写出；进度不会续期。
            connection.httpTimeout = ctx.executor().schedule(() -> { ctx.close(); },
                    connection.run.httpMillis, TimeUnit.MILLISECONDS);
        }

        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf input, List<Object> output) {
            if (rejected) {
                input.skipBytes(input.readableBytes());
                return;
            }
            if (!input.isReadable()) {
                return;
            }
            // 只判断有界、非空 ASCII 方法 token，不解析请求行。签名后的语法由 codec
            // 决定；非 tchar（如 MC packet id 0、首字节包长 0x20）立即原样回放。
            while (methodBytes < input.readableBytes()) {
                int value = input.getUnsignedByte(input.readerIndex() + methodBytes);
                if (value == ' ' && methodBytes > 0) {
                    routeHttp(ctx, input);
                    return;
                }
                if (!isTchar(value)) {
                    connection.game = true;
                    connection.release();
                    // 移除 decoder 时全部未读 cumulation 原样回放，包括长度字节。
                    ctx.pipeline().remove(this);
                    return;
                }
                if (methodBytes == MAX_METHOD_BYTES) {
                    reject(ctx, input);
                    return;
                }
                methodBytes++;
            }
        }

        private static boolean isTchar(int value) {
            return value >= '0' && value <= '9' || value >= 'A' && value <= 'Z'
                    || value >= 'a' && value <= 'z' || "!#$%&'*+-.^_`|~".indexOf(value) >= 0;
        }

        private void routeHttp(ChannelHandlerContext ctx, ByteBuf input) {
            if (!connection.run.acquireHttp(connection)) {
                reject(ctx, input);
                return;
            }
            connection.classificationTimeout.cancel(false);
            // 全部 HTTP handler 都插在嗅探器之后、原 MC 管线之前。
            // 移除 decoder 自动回放原始 ByteBuf；HTTP 终点不向后传播任何数据消息。
            HttpServerCodec codec = new HttpServerCodec(4096, 8192, 1024);
            BoundedRequestAggregator aggregator = new BoundedRequestAggregator();
            RequestHandler requestHandler = new RequestHandler(connection);
            ctx.pipeline().addAfter(ctx.name(), null, codec);
            ctx.pipeline().addAfter(ctx.pipeline().context(codec).name(), null, aggregator);
            ctx.pipeline().addAfter(ctx.pipeline().context(aggregator).name(), null, requestHandler);
            ctx.pipeline().remove(this);
        }

        private void reject(ChannelHandlerContext ctx, ByteBuf input) {
            rejected = true;
            input.skipBytes(input.readableBytes());
            ctx.close();
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            connection.release();
            super.channelInactive(ctx);
        }
    }
}
