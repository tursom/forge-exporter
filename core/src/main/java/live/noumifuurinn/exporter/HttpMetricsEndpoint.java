package live.noumifuurinn.exporter;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Java 8 可用的 TCP HTTP 传输，使用有界工作线程池提供指标文本。
 * 请求和响应超时默认均为十秒，但不会覆盖运维人员已设置的系统属性。
 * sun.net.httpserver 属性是 JDK 实现细节，影响整个 JVM，且由实现初始化时一次性读取；
 * 若其他模组可能先初始化 HttpServer，应在 JVM 启动时通过 -D 设置，运行时补默认值
 * 不保证改变已经缓存的配置。超时按周期检查，因此不是精确的墙钟截止时间。
 * 连接超时和有界队列不能限制任意采集回调的执行时间，也不能保证恶意流量下的可用性；
 * 耗时的目录扫描或阻塞回调仍可能占用工作线程，暴露到不可信网络时需要外部访问控制。
 */
public final class HttpMetricsEndpoint implements MetricsEndpoint {
    // 生命周期方法共用实例锁，避免启动、地址查询与关闭交错操作这两个资源引用。
    private HttpServer server;
    private ThreadPoolExecutor executor;

    /**
     * 绑定 TCP 地址并启动监听；重复启动不替换配置或回调，启动失败会清理部分资源。
     *
     * @param settings 监听配置；端口 0 表示由系统分配临时端口，非空 Unix socket 路径不受支持
     * @param scrape 可由两个 HTTP 工作线程并发调用的采集函数，返回非空 Prometheus 文本
     * @throws IOException 创建监听地址失败时抛出
     * @throws UnsupportedOperationException 请求 Unix socket 传输时抛出
     */
    @Override
    public synchronized void start(ExporterSettings settings, Supplier<String> scrape) throws IOException {
        if (server != null) {
            return;
        }
        if (!settings.getUnixSocketPath().isEmpty()) {
            throw new UnsupportedOperationException("Unix sockets require an injected MetricsEndpoint transport");
        }
        try {
            System.getProperties().putIfAbsent("sun.net.httpserver.maxReqTime", "10");
            System.getProperties().putIfAbsent("sun.net.httpserver.maxRspTime", "10");
            server = HttpServer.create(new InetSocketAddress(settings.getHost(), settings.getPort()), 128);
            // 两个守护线程加 32 个排队任务限制执行器资源；队列满时拒绝任务，
            // 不保证生成友好的 HTTP 错误响应，也不等同于对全部底层连接设置数量上限。
            executor = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(32), runnable -> {
                        Thread thread = new Thread(runnable, "exporter-http");
                        thread.setDaemon(true);
                        return thread;
                    }, new ThreadPoolExecutor.AbortPolicy());
            server.setExecutor(executor);
            server.createContext("/", exchange -> handle(exchange, scrape));
            server.start();
        } catch (IOException | RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /**
     * 只匹配 URI 的 /metrics 路径，查询参数不参与匹配；其他路径返回 404。
     * HEAD 同样执行采集但不写响应体；除此之外当前未限制请求方法。
     * 采集回调的运行时异常转换为无正文的 500，所有返回路径都会关闭 exchange。
     */
    private static void handle(HttpExchange exchange, Supplier<String> scrape) throws IOException {
        try {
            if (!"/metrics".equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            byte[] body;
            try {
                body = scrape.get().getBytes(StandardCharsets.UTF_8);
            } catch (RuntimeException failure) {
                exchange.sendResponseHeaders(500, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "text/plain; version=0.0.4; charset=utf-8");
            if ("HEAD".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
            if (body.length != 0) {
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(body);
                }
            }
        } finally {
            exchange.close();
        }
    }

    /** @return 实际绑定地址（含系统分配的端口）；尚未启动或关闭后返回 null */
    public synchronized InetSocketAddress getAddress() {
        return server == null ? null : server.getAddress();
    }

    /**
     * 立即停止监听并请求中断工作线程，可重复调用，也用于启动失败后的资源回收。
     * 不等待线程终止；忽略中断的采集回调可能继续执行。关闭不会撤销 JVM 全局超时属性。
     */
    @Override
    public synchronized void close() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }
}
