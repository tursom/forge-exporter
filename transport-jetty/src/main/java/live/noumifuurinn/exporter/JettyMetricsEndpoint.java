package live.noumifuurinn.exporter;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.gzip.GzipHandler;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.util.thread.QueuedThreadPool;

/**
 * Java 17+ 的 Jetty 12 指标传输端点，按配置和平台能力选择 TCP 或 Unix 域套接字。
 * 生命周期方法使用实例锁串行化；请求在 Jetty 工作线程调用 scrape，供应者必须支持并发读取，
 * 且不应直接访问游戏对象。适配层通过核心运行时提供已脱离游戏对象的采集状态。
 * 每次成功启动持有一套服务器与连接器，重复启动不替换配置；关闭或启动失败后可再次启动。
 */
public final class JettyMetricsEndpoint implements MetricsEndpoint {
    private static final String CONTENT_TYPE = "text/plain; version=0.0.4; charset=utf-8";

    private Server server;
    private ServerConnector tcpConnector;
    private OwnedUnixConnector unixConnector;

    /**
     * 创建有界守护线程池、单一监听连接器及 gzip 包装的指标处理器；同步锁不覆盖请求执行。
     * 非空 Unix 路径且平台支持时优先 Unix，否则选择 TCP。Unix 绑定失败不会转而占用 TCP 端口，
     * 而是与其他启动异常一起向上抛出；已有文件或套接字必须由其所有者处理。
     * server 在启动前就保存到字段，便于任何后续步骤失败时清理部分构造的资源。
     */
    @Override
    public synchronized void start(ExporterSettings settings, Supplier<String> scrape) throws Exception {
        if (server != null) {
            return;
        }
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(scrape, "scrape");
        try {
            // 限制传输线程规模并使用独立名称；守护线程不是免清理机制，关闭仍需显式停止 Jetty。
            QueuedThreadPool threads = new QueuedThreadPool(16, 2);
            threads.setName("exporter-jetty");
            threads.setDaemon(true);
            server = new Server(threads);
            server.setStopTimeout(5000);
            if (!settings.getUnixSocketPath().isEmpty() && isUnixSocketSupported()) {
                unixConnector = new OwnedUnixConnector(server, Path.of(settings.getUnixSocketPath()));
                server.addConnector(unixConnector);
            } else {
                tcpConnector = new ServerConnector(server, 1, 1);
                tcpConnector.setHost(settings.getHost());
                tcpConnector.setPort(settings.getPort());
                tcpConnector.setAcceptQueueSize(128);
                server.addConnector(tcpConnector);
            }
            // 压缩与内容协商交给 Jetty，业务处理器只生成未压缩的 Prometheus UTF-8 文本。
            GzipHandler gzip = new GzipHandler();
            gzip.setHandler(new MetricsHandler(scrape));
            server.setHandler(gzip);
            server.start();
        } catch (Exception | Error failure) {
            // 不让清理异常覆盖最初启动故障；close 还会清除字段，以便调用方修正配置后重试。
            try {
                close();
            } catch (Exception | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /** @return 已启动 TCP 的实际地址，包含系统分配的临时端口；未启动、已关闭或使用 Unix 时返回 null */
    public synchronized InetSocketAddress getAddress() {
        return tcpConnector == null || !tcpConnector.isStarted() ? null
                : new InetSocketAddress(tcpConnector.getHost(), tcpConnector.getLocalPort());
    }

    /**
     * 幂等关闭：先停止 Jetty，再显式关闭监听资源，最后销毁服务器，即使前一步失败也继续后续阶段。
     * 停止超时由启动时设置的五秒上限控制；整个关闭过程不保证在途 scrape 已成功返回。
     * 保留首个异常并附加后续异常，最终无论成功与否都撤销字段引用，使实例允许重新启动。
     */
    @Override
    public synchronized void close() throws Exception {
        Server closing = server;
        if (closing == null) {
            return;
        }
        Throwable failure = null;
        try {
            closing.stop();
        } catch (Exception | Error stopFailure) {
            failure = stopFailure;
        }
        // 连接器可能尚未进入已启动状态，单靠 Jetty 的 stop 不足以覆盖部分启动失败时已分配的资源。
        try {
            if (tcpConnector != null) {
                tcpConnector.close();
            }
            if (unixConnector != null) {
                unixConnector.closeTransport();
            }
        } catch (Exception | Error transportFailure) {
            failure = combine(failure, transportFailure);
        }
        try {
            closing.destroy();
        } catch (Exception | Error destroyFailure) {
            failure = combine(failure, destroyFailure);
        } finally {
            server = null;
            tcpConnector = null;
            unixConnector = null;
        }
        if (failure instanceof Exception exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    /** 多阶段关闭保留第一处故障作为主异常，其余作为受抑制异常供诊断。 */
    private static Throwable combine(Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    /**
     * Windows 直接走 TCP；其他系统实际打开并立即关闭 Unix 通道验证能力，不仅检查地址类是否存在。
     * 仅明确的能力不支持返回 false；IOException 仍向上传播，避免把资源耗尽等故障误判为可回退。
     */
    private static boolean isUnixSocketSupported() throws IOException {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) {
            return false;
        }
        try (ServerSocketChannel ignored = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            return true;
        } catch (UnsupportedOperationException unsupported) {
            return false;
        }
    }

    /**
     * Jetty 12 回调式 HTTP 处理器，只持有文本供应者，不持有 Minecraft 世界或玩家。
     * 每个命中路径的请求重新求值，保证读取当前采集状态；供应者的请求级失败不关闭整个端点。
     */
    private static final class MetricsHandler extends Handler.Abstract {
        private final Supplier<String> scrape;

        private MetricsHandler(Supplier<String> scrape) {
            this.scrape = scrape;
        }

        /**
         * 只比较 URI 路径，查询参数不影响匹配；非精确的 metrics 路径直接返回 404 且不触发采集。
         * 采集 RuntimeException 转为本次请求的 500；错误响应立即完成回调，正常写入交由 Jetty 完成。
         * HEAD 仍生成正文以计算 UTF-8 字节长度，但不发送正文；当前未额外限制其他 HTTP 方法。
         */
        @Override
        public boolean handle(Request request, Response response, Callback callback) {
            if (!"/metrics".equals(request.getHttpURI().getPath())) {
                response.setStatus(404);
                callback.succeeded();
                return true;
            }
            byte[] body;
            try {
                body = scrape.get().getBytes(StandardCharsets.UTF_8);
            } catch (RuntimeException failure) {
                response.setStatus(500);
                callback.succeeded();
                return true;
            }
            response.setStatus(200);
            response.getHeaders().put(HttpHeader.CONTENT_TYPE, CONTENT_TYPE);
            response.getHeaders().put(HttpHeader.CONTENT_LENGTH, body.length);
            response.write(true, "HEAD".equals(request.getMethod()) ? null : ByteBuffer.wrap(body), callback);
            return true;
        }
    }
}
