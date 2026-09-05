package live.noumifuurinn.exporter;

import org.junit.Test;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.SocketException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * 使用真实回环 TCP 连接验证 JDK HTTP 超时配置及慢请求后的工作线程恢复。
 * 生产默认值在独立 JVM 中检查，短超时场景由测试 JVM 启动参数配置，避免混淆
 * HttpServer 一次性读取的全局属性与测试运行期间修改属性的效果。
 */
public class HttpMetricsEndpointTest {
    /** 新建 JVM 隔离现有 HTTP 类初始化及系统属性；此用例检查默认值安装，不测十秒实耗时。 */
    @Test(timeout = 15000) public void productionTimeoutDefaultsAreInstalledInFreshJvm() throws Exception {
        String classpath = new File(HttpMetricsEndpointTest.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                + File.pathSeparator
                + new File(HttpMetricsEndpoint.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Process child = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(),
                "-cp", classpath, TimeoutDefaultsProbe.class.getName()).inheritIO().start();
        try {
            assertTrue("Fresh JVM did not exit", child.waitFor(10, TimeUnit.SECONDS));
            assertEquals("Fresh JVM timeout default check failed", 0, child.exitValue());
        } finally {
            child.destroyForcibly();
            assertTrue("Fresh JVM did not terminate", child.waitFor(2, TimeUnit.SECONDS));
        }
    }

    /** 子进程探针仅依赖核心类和 JDK，以退出码向父测试报告默认属性是否正确安装。 */
    public static final class TimeoutDefaultsProbe {
        /** args 不参与测试；先要求属性未设置，再启动端点验证两个十秒默认值。 */
        public static void main(String[] args) throws Exception {
            String[] properties = {"sun.net.httpserver.maxReqTime", "sun.net.httpserver.maxRspTime"};
            for (String property : properties) {
                if (System.getProperty(property) != null) {
                    throw new AssertionError("Probe requires unset property: " + property);
                }
            }
            ExporterSettings settings = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                    true, "127.0.0.1", 0, "");
            try (HttpMetricsEndpoint endpoint = new HttpMetricsEndpoint()) {
                endpoint.start(settings, () -> "");
                for (String property : properties) {
                    if (!"10".equals(System.getProperty(property))) {
                        throw new AssertionError("Missing ten-second default: " + property);
                    }
                }
            }
        }
    }

    /**
     * 两个不完整请求同时占住两个工作线程，等待服务端超时关闭后再发正常抓取。
     * 连续两轮核对 Thread 身份，证明原工作线程可恢复服务，而不是靠替换线程掩盖阻塞。
     * 这是请求头停滞场景的验证，不覆盖慢响应写出、无限回调或持续队列饱和。
     */
    @Test(timeout = 15000) public void stalledHeadersExpireAndExistingWorkersServeScrapes() throws Exception {
        // 这些属性由测试 JVM 命令行在 HTTP 实现类初始化之前设置；时间上限单位为秒，
        // 检查周期单位为毫秒。随后再次断言属性，确认端点不会覆盖显式配置。
        assertEquals("1", System.getProperty("sun.net.httpserver.maxReqTime"));
        assertEquals("1", System.getProperty("sun.net.httpserver.maxRspTime"));
        assertEquals("1000", System.getProperty("sun.net.httpserver.timerMillis"));
        ExporterSettings settings = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                true, "127.0.0.1", 0, "");
        AtomicReference<Thread> scrapeWorker = new AtomicReference<>();
        try (HttpMetricsEndpoint endpoint = new HttpMetricsEndpoint()) {
            endpoint.start(settings, () -> {
                scrapeWorker.set(Thread.currentThread());
                return "test_metric 1\n";
            });
            assertEquals("1", System.getProperty("sun.net.httpserver.maxReqTime"));
            assertEquals("1", System.getProperty("sun.net.httpserver.maxRspTime"));
            int port = endpoint.getAddress().getPort();
            Set<Thread> originalWorkers = null;
            for (int attempt = 0; attempt < 2; attempt++) {
                try (Socket first = partialRequest(port); Socket second = partialRequest(port)) {
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                    Set<Thread> blocked;
                    do {
                        blocked = headerWorkers();
                        if (blocked.size() == 2) { break; }
                        Thread.sleep(10);
                    } while (System.nanoTime() < deadline);
                    assertEquals("Both HTTP workers must be parsing incomplete headers", 2, blocked.size());
                    if (originalWorkers == null) { originalWorkers = blocked; }
                    assertEquals("Request executor workers were replaced", originalWorkers, blocked);
                    assertNull("Incomplete headers must not reach the scrape handler", scrapeWorker.get());
                    assertClosedByServer(first);
                    assertClosedByServer(second);
                }
                HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/metrics").openConnection();
                connection.setConnectTimeout(2000);
                connection.setReadTimeout(2000);
                try {
                    assertEquals(200, connection.getResponseCode());
                    try (InputStream input = connection.getInputStream()) {
                        byte[] expected = "test_metric 1\n".getBytes(StandardCharsets.UTF_8);
                        for (byte value : expected) { assertEquals(value, input.read()); }
                        assertEquals(-1, input.read());
                    }
                    assertTrue("Scrape must reuse a worker previously blocked on headers", originalWorkers.contains(scrapeWorker.get()));
                } finally {
                    connection.disconnect();
                }
                scrapeWorker.set(null);
            }
        }
    }

    /**
     * 只发送到一个尚未结束的请求头，故意省略行尾及头部终止空行，阻塞 JDK 请求解析器。
     * 客户端读取超时为五秒，给服务端的一秒上限和周期性过期检查留出调度余量。
     */
    private static Socket partialRequest(int port) throws Exception {
        Socket socket = new Socket();
        try {
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", port), 2000);
            socket.setSoTimeout(5000);
            socket.getOutputStream().write("GET /metrics HTTP/1.1\r\nHost: localhost\r\nX-Stalled: ".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return socket;
        } catch (Exception failure) {
            socket.close();
            throw failure;
        }
    }

    /** 接受服务端正常 EOF 或连接重置；客户端读取超时不被捕获，仍会让测试失败。 */
    private static void assertClosedByServer(Socket socket) throws Exception {
        try {
            assertEquals("Server must expire the incomplete request", -1, socket.getInputStream().read());
        } catch (SocketException reset) {
            // 关闭尚未接收完整的请求时，JDK 可能重置连接，而不是发送 FIN 正常结束。
        }
    }

    /**
     * 用线程名与 JDK 请求解析栈定位实际占用者，避免仅凭睡眠时长推断已进入阻塞状态。
     * 此探测有意依赖 sun.net.httpserver 实现类名，JDK 实现变化可能需要调整测试。
     */
    private static Set<Thread> headerWorkers() {
        Set<Thread> workers = new HashSet<>();
        Thread.getAllStackTraces().forEach((thread, stack) -> {
            if (!thread.getName().equals("exporter-http")) { return; }
            for (StackTraceElement frame : stack) {
                if (frame.getClassName().equals("sun.net.httpserver.Request")) {
                    workers.add(thread);
                    break;
                }
            }
        });
        return workers;
    }
}
