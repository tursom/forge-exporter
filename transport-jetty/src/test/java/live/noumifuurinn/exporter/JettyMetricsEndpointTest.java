package live.noumifuurinn.exporter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.StandardProtocolFamily;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.util.component.AbstractLifeCycle;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;

import static org.junit.Assert.*;

/**
 * Jetty 12 传输的真实网络回归测试，不通过模拟处理器绕过绑定、HTTP 编码或连接器生命周期。
 * TCP 使用回环地址和临时端口避免固定端口依赖；Unix 用临时目录隔离文件所有权与替换场景。
 * 覆盖协议行为、请求失败恢复、幂等启停及部分启动失败清理；Unix 不可用时通过假设跳过对应测试。
 * 单请求和 Unix 轮询有五秒期限，JUnit 另设二十秒用例超时，避免网络回归无限挂起。
 */
public class JettyMetricsEndpointTest {
    // 正文含非 ASCII 标签，用于区分 UTF-8 字节长度与 Java 字符串长度，并验证传输往返编码。
    private static final String METRICS = "# TYPE test_total counter\ntest_total{label=\"\u00e9\"} 7\n";
    private static final String CONTENT_TYPE = "text/plain; version=0.0.4; charset=utf-8";
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Rule
    public final Timeout timeout = Timeout.seconds(20);

    /** 连续请求应重新调用供应者；查询参数不影响路径匹配，未协商 gzip 时返回原始 Prometheus 文本。 */
    @Test
    public void tcpScrapeUsesCurrentSupplierAndPrometheusContentType() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings("", 0), () -> METRICS + "calls " + calls.incrementAndGet() + "\n");
            HttpResponse<byte[]> first = request(endpoint, "/metrics?query=ignored", "GET", false);
            assertEquals(200, first.statusCode());
            assertEquals(CONTENT_TYPE, first.headers().firstValue("Content-Type").orElseThrow());
            assertFalse(first.headers().firstValue("Content-Encoding").isPresent());
            assertEquals(METRICS + "calls 1\n", text(first));
            assertEquals(METRICS + "calls 2\n", text(request(endpoint, "/metrics", "GET", false)));
        }
    }

    /** 验证精确路由而非路径前缀匹配，并用计数器确认 404 的 GET/HEAD 都不触发昂贵采集。 */
    @Test
    public void unknownPathsReturn404WithoutScraping() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings("", 0), () -> { calls.incrementAndGet(); return METRICS; });
            for (String path : new String[]{"/", "/missing", "/metrics/", "/metrics-extra"}) {
                assertEquals(404, request(endpoint, path, "GET", false).statusCode());
            }
            HttpResponse<byte[]> head = request(endpoint, "/missing", "HEAD", false);
            assertEquals(404, head.statusCode());
            assertEquals(0, head.body().length);
            assertEquals(0, calls.get());
        }
    }

    /** HEAD 保留正常内容类型及正文的 UTF-8 字节长度，但线上响应体必须为空。 */
    @Test
    public void headHasHeadersButNoBody() throws Exception {
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings("", 0), () -> METRICS);
            HttpResponse<byte[]> response = request(endpoint, "/metrics", "HEAD", false);
            assertEquals(200, response.statusCode());
            assertEquals(CONTENT_TYPE, response.headers().firstValue("Content-Type").orElseThrow());
            assertEquals(METRICS.getBytes(StandardCharsets.UTF_8).length,
                    response.headers().firstValueAsLong("Content-Length").orElseThrow());
            assertEquals(0, response.body().length);
        }
    }

    /** 放大正文以满足 Jetty 压缩阈值，显式协商 gzip 后解压比对，验证包装器未改变指标内容。 */
    @Test
    public void gzipNegotiationCompressesMetrics() throws Exception {
        String metrics = METRICS.repeat(100);
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings("", 0), () -> metrics);
            HttpResponse<byte[]> response = request(endpoint, "/metrics", "GET", true);
            assertEquals(200, response.statusCode());
            assertEquals(CONTENT_TYPE, response.headers().firstValue("Content-Type").orElseThrow());
            assertEquals("gzip", response.headers().firstValue("Content-Encoding").orElseThrow());
            try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(response.body()))) {
                assertEquals(metrics, new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    /** 只让第一次采集抛错，验证 500 被限制在该请求，下一请求无需重启端点即可正常采集。 */
    @Test
    public void scrapeFailureReturns500AndNextRequestRecovers() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings("", 0), () -> {
                if (calls.getAndIncrement() == 0) {
                    throw new IllegalStateException("scrape failed");
                }
                return METRICS;
            });
            assertEquals(500, request(endpoint, "/metrics", "GET", false).statusCode());
            assertEquals(METRICS, text(request(endpoint, "/metrics", "GET", false)));
        }
    }

    /**
     * 同时覆盖未启动关闭、重复启动保留原供应者、重复关闭以及同端口重启。
     * 关闭后用真实连接探测监听已撤销，再重用原端口，避免只检查字段为空就误判资源释放成功。
     */
    @Test
    public void closeIsIdempotentAndEndpointCanRestartOnSameTcpPort() throws Exception {
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.close();
            endpoint.start(settings("", 0), () -> METRICS);
            InetSocketAddress address = endpoint.getAddress();
            endpoint.start(settings("", 0), () -> "should not replace the supplier");
            assertEquals(address, endpoint.getAddress());
            assertEquals(METRICS, text(request(endpoint, "/metrics", "GET", false)));
            endpoint.close();
            endpoint.close();
            assertNull(endpoint.getAddress());
            try (SocketChannel probe = SocketChannel.open()) {
                assertThrows(java.io.IOException.class, () -> probe.connect(address));
            }
            endpoint.start(settings("", address.getPort()), () -> "restarted 1\n");
            assertEquals("restarted 1\n", text(request(endpoint, "/metrics", "GET", false)));
        }
    }

    /** 由独立 ServerSocket 占住端口，竞争者失败不得关闭原所有者；释放后同一端点实例应可重试。 */
    @Test
    public void failedTcpBindDoesNotStopOwnerAndCanBeRetried() throws Exception {
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            int port;
            try (ServerSocket owner = new ServerSocket()) {
                owner.bind(new InetSocketAddress("127.0.0.1", 0));
                port = owner.getLocalPort();
                assertThrows(Exception.class, () -> endpoint.start(settings("", port), () -> METRICS));
                endpoint.close();
                assertFalse(owner.isClosed());
                assertNull(endpoint.getAddress());
            }
            endpoint.start(settings("", port), () -> METRICS);
            assertEquals(METRICS, text(request(endpoint, "/metrics", "GET", false)));
        }
    }

    /**
     * 临时模拟 Windows 分支，配置路径故意指向已有普通文件，验证回退 TCP 不触碰该文件。
     * os.name 是进程全局属性，内层 finally 必须恢复原值；此用例不应与依赖该属性的用例并行。
     */
    @Test
    public void windowsFallsBackToTcpWithoutTouchingConfiguredPath() throws Exception {
        Path path = temporary.newFile("leave-alone.sock").toPath();
        Files.writeString(path, "existing");
        String original = System.getProperty("os.name");
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            try {
                System.setProperty("os.name", "Windows 11");
                endpoint.start(settings(path.toString(), 0), () -> METRICS);
            } finally {
                if (original == null) {
                    System.clearProperty("os.name");
                } else {
                    System.setProperty("os.name", original);
                }
            }
            assertNotNull(endpoint.getAddress());
            assertEquals(METRICS, text(request(endpoint, "/metrics", "GET", false)));
        }
        assertEquals("existing", Files.readString(path));
    }

    /** 在真实 Unix socket 上传输 HTTP，关闭后应删除自己绑定的文件，并允许同一路径重新绑定。 */
    @Test
    public void unixScrapeCleanupAndRestart() throws Exception {
        assumeUnixSupported();
        Path path = temporary.getRoot().toPath().resolve("metrics.sock");
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings(path.toString(), 0), () -> METRICS);
            assertNull(endpoint.getAddress());
            assertUnixMetrics(path);
            endpoint.close();
            assertFalse(Files.exists(path));
            endpoint.close();
            endpoint.start(settings(path.toString(), 0), () -> METRICS);
            assertUnixMetrics(path);
        }
        assertFalse(Files.exists(path));
    }

    /**
     * 多次竞争同一 Unix 路径，每次失败后原端点仍须可抓取，证明失败清理未删除或关闭别人的 socket。
     * 原所有者退出后再让竞争者启动，验证失败不会使竞争者永久失去重试能力。
     */
    @Test
    public void unixConflictDoesNotDeleteOrStopExistingSocket() throws Exception {
        assumeUnixSupported();
        Path path = temporary.getRoot().toPath().resolve("metrics.sock");
        try (JettyMetricsEndpoint owner = new JettyMetricsEndpoint();
             JettyMetricsEndpoint contender = new JettyMetricsEndpoint()) {
            owner.start(settings(path.toString(), 0), () -> METRICS);
            for (int attempt = 0; attempt < 3; attempt++) {
                assertThrows(Exception.class, () -> contender.start(settings(path.toString(), 0), () -> METRICS));
                contender.close();
                assertTrue(Files.exists(path));
                assertUnixMetrics(path);
            }
            owner.close();
            contender.start(settings(path.toString(), 0), () -> METRICS);
            assertUnixMetrics(path);
        }
        assertFalse(Files.exists(path));
    }

    /**
     * 在连接器已绑定、父类受管理组件启动时注入异常，覆盖比 bind 冲突更晚的部分启动失败。
     * 同时断言故障发生前确有路径、失败后通道已清空且路径已删除，再真实重绑确认清理完整。
     */
    @Test
    public void unixFailureAfterBindClosesChannelAndRemovesOwnedSocket() throws Exception {
        assumeUnixSupported();
        Path path = temporary.getRoot().toPath().resolve("failed.sock");
        QueuedThreadPool threads = new QueuedThreadPool(16, 2);
        threads.setDaemon(true);
        Server server = new Server(threads);
        OwnedUnixConnector connector = new OwnedUnixConnector(server, path);
        AtomicBoolean boundBeforeFailure = new AtomicBoolean();
        // 受管理的故障注入组件在 super.doStart 阶段执行，保证测试确实越过了通道绑定步骤。
        connector.addBean(new AbstractLifeCycle() {
            @Override
            protected void doStart() throws Exception {
                boundBeforeFailure.set(Files.exists(path));
                throw new java.io.IOException("injected failure after bind");
            }
        }, true);
        server.addConnector(connector);
        try {
            assertThrows(Exception.class, server::start);
            assertTrue(boundBeforeFailure.get());
            assertNull(connector.getTransport());
            assertFalse(Files.exists(path));
        } finally {
            try {
                server.stop();
            } finally {
                server.destroy();
            }
        }
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            endpoint.start(settings(path.toString(), 0), () -> METRICS);
            assertUnixMetrics(path);
        }
        assertFalse(Files.exists(path));
    }

    /** 普通文件、有效符号链接和悬空符号链接都应使绑定失败；用不跟随链接的存在性检查防止漏检。 */
    @Test
    public void unixConflictPreservesRegularFilesAndSymlinks() throws Exception {
        assumeUnixSupported();
        Path existing = temporary.newFile("existing.sock").toPath();
        Files.writeString(existing, "unrelated");
        Path link = existing.resolveSibling("link.sock");
        Files.createSymbolicLink(link, existing);
        Path dangling = existing.resolveSibling("dangling.sock");
        Files.createSymbolicLink(dangling, existing.resolveSibling("absent"));
        try (JettyMetricsEndpoint endpoint = new JettyMetricsEndpoint()) {
            for (Path path : new Path[]{existing, link, dangling}) {
                assertThrows(Exception.class, () -> endpoint.start(settings(path.toString(), 0), () -> METRICS));
                endpoint.close();
                assertTrue(Files.exists(path, LinkOption.NOFOLLOW_LINKS));
            }
        }
        assertEquals("unrelated", Files.readString(existing));
        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.isSymbolicLink(dangling));
    }

    /**
     * 将原 socket 移走后在同名路径绑定新端点，制造“路径相同但文件身份不同”的清理条件。
     * 旧端点关闭不能破坏替代端点；移走的原文件由测试自己删除，因为连接器不追踪重命名后的路径。
     */
    @Test
    public void closeDoesNotDeleteSocketThatReplacedOwnedPath() throws Exception {
        assumeUnixSupported();
        Path path = temporary.getRoot().toPath().resolve("metrics.sock");
        Path moved = path.resolveSibling("moved.sock");
        try (JettyMetricsEndpoint first = new JettyMetricsEndpoint();
             JettyMetricsEndpoint replacement = new JettyMetricsEndpoint()) {
            first.start(settings(path.toString(), 0), () -> METRICS);
            Files.move(path, moved);
            replacement.start(settings(path.toString(), 0), () -> METRICS);
            first.close();
            assertTrue(Files.exists(path));
            assertUnixMetrics(path);
        } finally {
            Files.deleteIfExists(moved);
        }
        assertFalse(Files.exists(path));
    }

    /** 已启动端点的第二次 start 不得改写路径所有权，否则关闭时可能误删另一正常端点的 socket。 */
    @Test
    public void repeatedStartCannotChangeOwnedSocketPath() throws Exception {
        assumeUnixSupported();
        Path firstPath = temporary.getRoot().toPath().resolve("first.sock");
        Path secondPath = firstPath.resolveSibling("second.sock");
        try (JettyMetricsEndpoint first = new JettyMetricsEndpoint();
             JettyMetricsEndpoint second = new JettyMetricsEndpoint()) {
            first.start(settings(firstPath.toString(), 0), () -> METRICS);
            second.start(settings(secondPath.toString(), 0), () -> METRICS);
            first.start(settings(secondPath.toString(), 0), () -> "ignored");
            first.close();
            assertFalse(Files.exists(firstPath));
            assertUnixMetrics(secondPath);
        }
    }

    /** 直接构造核心设置以允许端口 0 请求临时端口，不经过生产配置模板中最小端口为 1 的校验。 */
    private static ExporterSettings settings(String path, int port) {
        return new ExporterSettings("test", Collections.emptyMap(), Collections.emptyMap(),
                true, "127.0.0.1", port, path);
    }

    /** 按实际绑定端口发出真实 TCP HTTP 请求，保留原始字节以独立验证 gzip 和 UTF-8。 */
    private static HttpResponse<byte[]> request(JettyMetricsEndpoint endpoint, String path,
                                                 String method, boolean gzip) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + endpoint.getAddress().getPort() + path))
                .timeout(Duration.ofSeconds(5))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (gzip) {
            request.header("Accept-Encoding", "gzip");
        }
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** 未压缩响应统一按协议声明的 UTF-8 解码，不依赖测试主机默认字符集。 */
    private static String text(HttpResponse<byte[]> response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    /**
     * 平台确实不支持 Unix 时跳过用例；打开通道产生的普通 I/O 异常仍作为失败暴露，不能伪装成跳过。
     */
    private static void assumeUnixSupported() throws Exception {
        Assume.assumeFalse(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows"));
        try (ServerSocketChannel ignored = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            // 实际打开通道检查平台能力，仅构造 Unix 地址并不足以证明系统支持。
        } catch (UnsupportedOperationException unsupported) {
            Assume.assumeNoException(unsupported);
        }
    }

    /**
     * JDK HttpClient 不直接接受 Unix 地址，此处通过 SocketChannel 发送最小 HTTP/1.1 请求。
     * 非阻塞连接、写入和读取共享一个截止时间；请求要求关闭连接，以 EOF 界定完整响应。
     * 断言当前固定长度、未压缩响应的状态行、内容类型和正文；这是测试探针，不是通用 HTTP 解析器。
     */
    private static void assertUnixMetrics(Path path) throws Exception {
        try (SocketChannel socket = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            socket.configureBlocking(false);
            socket.connect(UnixDomainSocketAddress.of(path));
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (!socket.finishConnect()) {
                awaitIo(deadline);
            }
            ByteBuffer request = StandardCharsets.US_ASCII.encode(
                    "GET /metrics HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");
            while (request.hasRemaining()) {
                if (socket.write(request) == 0) {
                    awaitIo(deadline);
                }
            }
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            ByteBuffer buffer = ByteBuffer.allocate(8192);
            int read;
            while ((read = socket.read(buffer)) != -1) {
                if (read == 0) {
                    awaitIo(deadline);
                } else {
                    response.write(buffer.array(), 0, read);
                    buffer.clear();
                }
            }
            String http = response.toString(StandardCharsets.UTF_8);
            assertTrue(http, http.startsWith("HTTP/1.1 200 "));
            int bodyStart = http.indexOf("\r\n\r\n");
            assertTrue(http, bodyStart > 0);
            assertTrue(http, http.substring(0, bodyStart).toLowerCase(Locale.ROOT)
                    .contains("content-type: " + CONTENT_TYPE));
            assertEquals(METRICS, http.substring(bodyStart + 4));
        }
    }

    /** 无 I/O 进展时短暂让出线程并检查统一期限，不以长固定睡眠假定服务器已准备好。 */
    private static void awaitIo(long deadline) throws InterruptedException {
        if (System.nanoTime() >= deadline) {
            fail("Timed out waiting for Unix socket HTTP response");
        }
        Thread.sleep(1);
    }
}
