package live.noumifuurinn.exporter;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.*;

public class MinecraftPortMetricsEndpointTest {
    static ExporterSettings settings() {
        return new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                true, "deliberately.invalid", 0, "");
    }

    @Test
    public void fragmentedGetNeverReachesMinecraftInboundOrOutboundHandlers() throws Exception {
        try (Fixture f = new Fixture(() -> "metric 1\n")) {
            f.send("G");
            assertTrue(f.child.isOpen());
            assertNull(f.child.readInbound());
            f.send("E");
            assertNull(f.child.readInbound());
            f.send("T /metrics?query=yes HTTP/1.1\r\nHost: localhost\r\n\r\n");
            String response = f.response();
            assertTrue(response, response.startsWith("HTTP/1.1 200 OK\r\n"));
            assertTrue(response, response.contains("content-type: text/plain; version=0.0.4; charset=utf-8\r\n"));
            assertTrue(response, response.contains("connection: close\r\n"));
            assertTrue(response, response.endsWith("\r\n\r\nmetric 1\n"));
            assertNull("HTTP 原始字节和 HttpObject 都不能到达 MC", f.child.readInbound());
            assertEquals(1, f.inactive);
        }
    }

    @Test
    public void headHasGetContentLengthButNoBody() throws Exception {
        try (Fixture f = new Fixture(() -> "metric 1\n")) {
            f.send("HEAD /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n");
            String response = f.response();
            assertTrue(response, response.contains("content-length: 9\r\n"));
            assertTrue(response, response.endsWith("\r\n\r\n"));
        }
    }

    @Test
    public void allRecognizedMethodsRequireASpaceAndStayOutOfMinecraft() throws Exception {
        for (String method : new String[] {"GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "CONNECT", "TRACE"}) {
            try (Fixture f = new Fixture(() -> "ok\n")) {
                for (char c : method.toCharArray()) {
                    f.send(String.valueOf(c));
                    assertNull(f.child.readInbound());
                    assertTrue(f.child.isOpen());
                }
                f.send(" /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n");
                String response = f.response();
                assertTrue(response, response.startsWith("HTTP/1.1 " +
                        (method.equals("GET") || method.equals("HEAD") ? "200" : "405")));
                assertNull(f.child.readInbound());
            }
        }
    }

    @Test
    public void bytewisePropfindIs405AndNeverReachesMinecraft() throws Exception {
        try (Fixture f = new Fixture(() -> { throw new AssertionError("Must not scrape"); })) {
            String request = "PROPFIND /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n";
            for (char c : request.toCharArray()) {
                f.send(String.valueOf(c));
                assertNull("HTTP byte must not reach Minecraft: " + c, f.child.readInbound());
            }
            String response = f.response();
            assertTrue(response, response.startsWith("HTTP/1.1 405"));
            assertTrue(response, response.contains("allow: GET, HEAD\r\n"));
        }
    }

    @Test
    public void customLowercaseAndAllTcharMethodsAreHttpButNotAllowed() throws Exception {
        for (String method : new String[] {"get", "head", "custom", "M-SEARCH", "!#$%&'*+-.^_`|~0123456789AZaz"}) {
            try (Fixture f = new Fixture(() -> { throw new AssertionError("Must not scrape"); })) {
                for (char c : method.toCharArray()) {
                    f.send(String.valueOf(c));
                    assertNull(method, f.child.readInbound());
                    assertTrue(method, f.child.isOpen());
                }
                f.send(" /metrics HTTP/1.1\r\n\r\n");
                String response = f.response();
                assertTrue(method + ": " + response, response.startsWith("HTTP/1.1 405"));
                assertNull(f.child.readInbound());
            }
        }
    }

    @Test
    public void thirtyTwoByteMethodWaitsForSpaceAndIsHttp() throws Exception {
        try (Fixture f = new Fixture(() -> { throw new AssertionError("Must not scrape"); })) {
            for (int i = 0; i < 32; i++) {
                f.send("M");
                assertTrue(f.child.isOpen());
                assertNull(f.child.readInbound());
            }
            f.send(" /metrics HTTP/1.1\r\n\r\n");
            assertTrue(f.response().startsWith("HTTP/1.1 405"));
            assertNull(f.child.readInbound());
        }
    }

    @Test
    public void overlongMethodClosesWithoutReplayingToMinecraft() throws Exception {
        String token = String.join("", Collections.nCopies(33, "G"));
        for (boolean fragmented : new boolean[] {false, true}) {
            try (Fixture f = new Fixture(() -> { throw new AssertionError("Must not scrape"); })) {
                if (fragmented) {
                    for (char c : token.toCharArray()) {
                        f.send(String.valueOf(c));
                        assertNull(f.child.readInbound());
                    }
                } else {
                    f.send(token + " /metrics HTTP/1.1\r\n\r\n");
                }
                assertFalse("Overlong signature must close, not become game traffic", f.child.isOpen());
                assertNull(f.child.readInbound());
                assertNull(f.child.readOutbound());
            }
        }
    }

    @Test
    public void extraSpacesAndMalformedRequestLineAreHandledByHttpCodec() throws Exception {
        String[][] cases = {
                {"GET  /metrics HTTP/1.1\r\n\r\n", "200"},
                {"GET /metrics\r\n\r\n", "400"},
                {"PROPFIND /metrics HTTP/x.y\r\n\r\n", "400"}
        };
        for (String[] entry : cases) {
            try (Fixture f = new Fixture(() -> "ok")) {
                f.send(entry[0]);
                assertNull(f.child.readInbound());
                String response = f.response();
                assertTrue(response, response.startsWith("HTTP/1.1 " + entry[1]));
            }
        }
    }

    @Test
    public void explicitNonHttpPrefixesReplayImmediatelyIncludingNonzeroReaderIndex() throws Exception {
        for (byte[] bytes : new byte[][] {{1, 0, 47}, {0x20, 0}, {'G', 'X', 0}, {'G', 'E', 'T', 0}, {(byte) 0xfe, 1}, {0x16, 3, 1}}) {
            try (Fixture f = new Fixture(() -> "unused")) {
                ByteBuf buffer = Unpooled.buffer().writeByte(99).writeBytes(bytes);
                buffer.readByte();
                f.child.writeInbound(buffer);
                ByteBuf replay = f.child.readInbound();
                byte[] actual = new byte[replay.readableBytes()];
                replay.readBytes(actual).release();
                assertArrayEquals(bytes, actual);
                assertEquals(0, buffer.refCnt());
                f.endpoint.close();
                f.child.runPendingTasks();
                assertTrue(f.child.isOpen());
            }
        }
    }

    @Test
    public void wrongPathAndWrongMethodDoNotScrapeAndUpgradeIsRejected() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String[][] cases = {
                {"GET /other HTTP/1.1\r\n\r\n", "404"},
                {"POST /metrics HTTP/1.1\r\n\r\n", "405"},
                {"PROPFIND /other HTTP/1.1\r\n\r\n", "405"},
                {"GET /metrics HTTP/1.1\r\nUpgrade: h2c\r\nConnection: Upgrade\r\n\r\n", "400"},
                {"GET /metrics HTTP/x.y\r\n\r\n", "400"}
        };
        for (String[] entry : cases) {
            try (Fixture f = new Fixture(() -> { calls.incrementAndGet(); return "unused"; })) {
                f.send(entry[0]);
                String response = f.response();
                assertTrue(response, response.startsWith("HTTP/1.1 " + entry[1]));
                if (entry[1].equals("405")) {
                    assertTrue(response, response.contains("allow: GET, HEAD\r\n"));
                }
                assertNull(f.child.readInbound());
            }
        }
        assertEquals(0, calls.get());
    }

    @Test
    public void oversizedHeadersAndBodiesAreBoundedAndClosed() throws Exception {
        String large = String.join("", Collections.nCopies(9000, "x"));
        String[][] cases = {
                {"GET /metrics HTTP/1.1\r\nX-Large: " + large + "\r\n\r\n", "431"},
                {"POST /metrics HTTP/1.1\r\nContent-Length: 1025\r\n\r\n", "413"},
                {"POST /metrics HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n401\r\n"
                        + large.substring(0, 1025) + "\r\n0\r\n\r\n", "413"}
        };
        for (String[] entry : cases) {
            try (Fixture f = new Fixture(() -> { throw new AssertionError("不可采集"); })) {
                f.send(entry[0]);
                String response = f.response();
                assertTrue(response, response.startsWith("HTTP/1.1 " + entry[1]));
                assertTrue(response, response.contains("connection: close\r\n"));
                assertNull(f.child.readInbound());
            }
        }
    }

    @Test
    public void pipelinedSecondRequestCannotScrapeOrProduceAnotherResponse() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (Fixture f = new Fixture(() -> { calls.incrementAndGet(); return "one\n"; })) {
            f.send("GET /metrics HTTP/1.1\r\n\r\nPOST /metrics HTTP/1.1\r\nContent-Length: 999999\r\n\r\n");
            String response = f.response();
            assertTrue(response, response.startsWith("HTTP/1.1 200"));
            assertEquals(response.indexOf("HTTP/1.1"), response.lastIndexOf("HTTP/1.1"));
            assertEquals(1, calls.get());
        }
    }

    @Test
    public void workerExceptionIs500AndScrapeRunsOnDedicatedThread() throws Exception {
        AtomicReference<String> thread = new AtomicReference<>();
        try (Fixture f = new Fixture(() -> {
            thread.set(Thread.currentThread().getName());
            throw new IllegalStateException("private failure");
        })) {
            f.send("GET /metrics HTTP/1.1\r\n\r\n");
            String response = f.response();
            assertTrue(response, response.startsWith("HTTP/1.1 500"));
            assertFalse(response, response.contains("private failure"));
            assertTrue(thread.get(), thread.get().startsWith("exporter-netty-scrape"));
        }
    }

    @Test
    public void ambiguousAndSilentConnectionsExpireButGameTimeoutIsRemoved() throws Exception {
        for (String prefix : new String[] {"", "G", "GE"}) {
            try (Fixture f = new Fixture(() -> "unused", 40, 1000, 64)) {
                if (!prefix.isEmpty()) { f.send(prefix); }
                Thread.sleep(65);
                f.child.runScheduledPendingTasks();
                assertFalse(f.child.isOpen());
                assertNull(f.child.readInbound());
            }
        }
        try (Fixture f = new Fixture(() -> "unused", 40, 60, 64)) {
            f.child.writeInbound(Unpooled.wrappedBuffer(new byte[] {1, 0}));
            ((ByteBuf) f.child.readInbound()).release();
            Thread.sleep(80);
            f.child.runScheduledPendingTasks();
            assertTrue(f.child.isOpen());
        }
    }

    @Test
    public void httpHasAbsoluteDeadlineForBothHeadersAndWorker() throws Exception {
        try (Fixture f = new Fixture(() -> "unused", 30, 90, 64)) {
            f.send("GET ");
            Thread.sleep(45);
            f.child.runScheduledPendingTasks();
            assertTrue("HTTP 分流应取消首包歧义时限", f.child.isOpen());
            f.send("/metrics HTTP/1.1\r\nX-Slow: ");
            Thread.sleep(65);
            f.child.runScheduledPendingTasks();
            assertFalse("收取进度不能延长绝对时限", f.child.isOpen());
        }
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        try (Fixture f = new Fixture(() -> {
            entered.countDown();
            try { new CountDownLatch(1).await(); }
            catch (InterruptedException stop) { interrupted.countDown(); Thread.currentThread().interrupt(); }
            return "late";
        }, 100, 150, 64)) {
            f.send("GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            Thread.sleep(180);
            f.child.runScheduledPendingTasks();
            assertFalse(f.child.isOpen());
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
            assertNull(f.child.readOutbound());
        }
    }

    @Test
    public void workerQueueSaturatesAtTwoRunningPlusSixteenQueuedAndCancellationFreesSlot() throws Exception {
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        try (Fixture f = new Fixture(() -> {
            calls.incrementAndGet();
            entered.countDown();
            try { release.await(); } catch (InterruptedException stop) { Thread.currentThread().interrupt(); }
            return "ok\n";
        })) {
            List<EmbeddedChannel> accepted = new ArrayList<>();
            accepted.add(f.child);
            f.send("GET /metrics HTTP/1.1\r\n\r\n");
            EmbeddedChannel second = f.accept();
            accepted.add(second);
            send(second, "GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            for (int i = 0; i < 16; i++) {
                EmbeddedChannel queued = f.accept();
                accepted.add(queued);
                send(queued, "GET /metrics HTTP/1.1\r\n\r\n");
            }
            EmbeddedChannel rejected = f.accept();
            send(rejected, "GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue(response(rejected).startsWith("HTTP/1.1 503"));
            assertEquals(2, calls.get());
            accepted.get(2).close();
            EmbeddedChannel replacement = f.accept();
            send(replacement, "GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue("取消的排队任务必须立即移除", replacement.isOpen());
            release.countDown();
            for (EmbeddedChannel channel : accepted) {
                if (channel != accepted.get(2)) {
                    assertTrue(response(channel).startsWith("HTTP/1.1 200"));
                }
            }
            assertTrue(response(replacement).startsWith("HTTP/1.1 200"));
            assertEquals(18, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test
    public void closeClosesHttpAndPendingButPreservesParentsOtherHandlersAndGame() throws Exception {
        try (Fixture f = new Fixture(() -> "unused")) {
            io.netty.channel.ChannelInboundHandlerAdapter foreign = new io.netty.channel.ChannelInboundHandlerAdapter();
            f.parent.pipeline().addLast("foreign-mod", foreign);
            f.send("GET /metrics HTTP/1.1\r\nX-Pending: ");
            EmbeddedChannel pending = f.accept();
            send(pending, "GE");
            EmbeddedChannel game = f.accept();
            game.writeInbound(Unpooled.wrappedBuffer(new byte[] {1, 0}));
            ((ByteBuf) game.readInbound()).release();
            f.endpoint.close();
            f.child.runPendingTasks();
            pending.runPendingTasks();
            game.runPendingTasks();
            assertFalse(f.child.isOpen());
            assertFalse(pending.isOpen());
            assertTrue(game.isOpen());
            assertTrue(f.parent.isOpen());
            assertSame(foreign, f.parent.pipeline().get("foreign-mod"));
            EmbeddedChannel untouched = f.accept();
            send(untouched, "GET /metrics HTTP/1.1\r\n\r\n");
            ByteBuf forwarded = untouched.readInbound();
            assertNotNull(forwarded);
            forwarded.release();
        }
    }

    @Test
    public void onlyIdentifiedHttpUsesQuotaAndClosingHttpReleasesItsSlot() throws Exception {
        try (Fixture f = new Fixture(() -> "ok", 5000, 10000, 1)) {
            EmbeddedChannel pending = f.accept();
            send(pending, "G");
            assertTrue("Pending connections must not consume HTTP quota", pending.isOpen());
            f.send("GET /metrics HTTP/1.1\r\nHost: ");
            EmbeddedChannel game = f.accept();
            byte[] handshake = validHandshakeWithLengthByteG();
            game.writeInbound(Unpooled.wrappedBuffer(handshake));
            ByteBuf replay = game.readInbound();
            assertNotNull("Full HTTP quota must not reject Minecraft", replay);
            byte[] actual = new byte[replay.readableBytes()];
            replay.readBytes(actual).release();
            assertArrayEquals(handshake, actual);
            send(pending, "ET /metrics HTTP/1.1\r\n\r\n");
            assertFalse("The extra HTTP connection must be rejected", pending.isOpen());
            assertNull(pending.readInbound());
            f.child.close();
            EmbeddedChannel http = f.accept();
            send(http, "GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue(response(http).startsWith("HTTP/1.1 200"));
            f.endpoint.close();
            game.runPendingTasks();
            assertTrue(game.isOpen());
        }
    }

    @Test
    public void moreThanSixtyFourPendingConnectionsAreTrackedAndClosedWithoutUsingHttpQuota() throws Exception {
        try (Fixture f = new Fixture(() -> "ok", 5000, 10000, 1)) {
            for (int i = 0; i < 65; i++) {
                EmbeddedChannel pending = f.accept();
                send(pending, "G");
                assertTrue(pending.isOpen());
                assertNull(pending.readInbound());
            }
            f.send("GET /metrics HTTP/1.1\r\n\r\n");
            assertTrue(f.response().startsWith("HTTP/1.1 200"));
            f.endpoint.close();
            for (EmbeddedChannel pending : f.additional) {
                pending.runPendingTasks();
                assertFalse(pending.isOpen());
                assertNull(pending.readInbound());
            }
        }
    }

    @Test
    public void pendingTokenProgressDoesNotRenewTheClassificationDeadline() throws Exception {
        try (Fixture f = new Fixture(() -> "unused", 200, 1000, 1)) {
            f.send("P");
            Thread.sleep(120);
            f.child.runScheduledPendingTasks();
            assertTrue(f.child.isOpen());
            f.send("R");
            assertNull(f.child.readInbound());
            Thread.sleep(120);
            f.child.runScheduledPendingTasks();
            assertFalse(f.child.isOpen());
            assertNull(f.child.readInbound());
        }
    }

    @Test
    public void restartUsesNewSupplierAndUnixIsTheOnlySettingsTransportValidation() throws Exception {
        EmbeddedChannel parent = new EmbeddedChannel();
        MinecraftPortMetricsEndpoint endpoint = new MinecraftPortMetricsEndpoint(Collections.singletonList(parent));
        try {
            ExporterSettings unix = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                    true, "ignored", 0, "/tmp/not-used.sock");
            try {
                endpoint.start(unix, () -> "wrong");
                fail("Unix 必须拒绝");
            } catch (UnsupportedOperationException expected) { }
            for (String expected : new String[] {"old", "new"}) {
                // disabled 由外部 runtime 处理，直接 start 不读取 enabled 或 host。
                ExporterSettings disabled = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                        false, "not-a-bind-address", 0, "");
                endpoint.start(disabled, () -> expected);
                endpoint.start(settings(), () -> "must-not-replace");
                EmbeddedChannel child = new EmbeddedChannel();
                parent.writeInbound(child);
                parent.readInbound();
                send(child, "GET /metrics HTTP/1.1\r\n\r\n");
                assertTrue(response(child).endsWith("\r\n\r\n" + expected));
                child.finishAndReleaseAll();
                endpoint.close();
                endpoint.close();
                assertTrue(parent.isOpen());
            }
        } finally {
            endpoint.close();
            parent.finishAndReleaseAll();
        }
    }

    @Test
    public void acceptedButNotRegisteredChildIsClosedIfEndpointStopsBeforeInitialization() throws Exception {
        EmbeddedChannel parent = new EmbeddedChannel();
        EmbeddedChannel child = new EmbeddedChannel(false, false);
        java.util.List<String> lifecycle = new java.util.ArrayList<>();
        MinecraftPortMetricsEndpoint endpoint = new MinecraftPortMetricsEndpoint(Collections.singletonList(parent));
        try {
            endpoint.start(settings(), () -> "unused");
            parent.writeInbound(child);
            assertSame(child, parent.readInbound());
            // 模拟 ServerBootstrapAcceptor 之后才添加的 vanilla initializer。
            child.pipeline().addLast(new io.netty.channel.ChannelInitializer<io.netty.channel.Channel>() {
                @Override protected void initChannel(io.netty.channel.Channel channel) {
                    channel.pipeline().addLast(new io.netty.channel.ChannelInboundHandlerAdapter() {
                        @Override public void channelActive(io.netty.channel.ChannelHandlerContext ctx) {
                            lifecycle.add("active");
                            ctx.fireChannelActive();
                        }
                        @Override public void channelInactive(io.netty.channel.ChannelHandlerContext ctx) {
                            lifecycle.add("inactive");
                            ctx.fireChannelInactive();
                        }
                    });
                }
            });
            assertFalse(child.isRegistered());
            endpoint.close();
            child.register();
            child.runPendingTasks();
            assertEquals("不能在 vanilla channelActive 设置 channel 前触发 inactive",
                    java.util.Arrays.asList("active", "inactive"), lifecycle);
            assertFalse("已经接纳但尚未注册的待分类连接也必须关闭", child.isOpen());
            assertTrue(parent.isOpen());
        } finally {
            endpoint.close();
            child.finishAndReleaseAll();
            parent.finishAndReleaseAll();
        }
    }

    @Test
    public void partialStartFailureRollsBackAndCanRestartAfterParentBecomesAvailable() throws Exception {
        EmbeddedChannel first = new EmbeddedChannel();
        EmbeddedChannel second = new EmbeddedChannel(false, false);
        MinecraftPortMetricsEndpoint endpoint = new MinecraftPortMetricsEndpoint(java.util.Arrays.asList(first, second));
        try {
            int handlersBefore = first.pipeline().toMap().size();
            try {
                endpoint.start(settings(), () -> "failed");
                fail("未注册的第二个 parent 应使 start 失败");
            } catch (IllegalStateException expected) { }
            first.runPendingTasks();
            assertEquals(handlersBefore, first.pipeline().toMap().size());
            assertTrue(first.isOpen());
            assertTrue(second.isOpen());
            second.register();
            endpoint.start(settings(), () -> "restart");
            for (EmbeddedChannel parent : new EmbeddedChannel[] {first, second}) {
                EmbeddedChannel child = new EmbeddedChannel();
                try {
                    parent.writeInbound(child);
                    assertSame(child, parent.readInbound());
                    send(child, "GET /metrics HTTP/1.1\r\n\r\n");
                    assertTrue(response(child).endsWith("\r\n\r\nrestart"));
                } finally { child.finishAndReleaseAll(); }
            }
        } finally {
            endpoint.close();
            first.finishAndReleaseAll();
            second.finishAndReleaseAll();
        }
    }

    @Test
    public void disabledRuntimeDoesNotInstallTransportEvenWithNoListeningChannels() throws Exception {
        MinecraftPortMetricsEndpoint endpoint = new MinecraftPortMetricsEndpoint(Collections.emptyList());
        ExporterSettings disabled = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                false, "unused", 0, "");
        try (ExporterRuntime runtime = new ExporterRuntime(disabled, endpoint)) {
            runtime.start();
            assertNotNull(runtime.scrape());
        }
    }

    static void send(EmbeddedChannel channel, String data) {
        channel.writeInbound(Unpooled.copiedBuffer(data, StandardCharsets.US_ASCII));
    }

    static String response(EmbeddedChannel child) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        StringBuilder text = new StringBuilder();
        do {
            child.runPendingTasks();
            child.runScheduledPendingTasks();
            ByteBuf buffer;
            while ((buffer = child.readOutbound()) != null) {
                text.append(buffer.toString(StandardCharsets.UTF_8));
                buffer.release();
            }
            if (!child.isOpen()) { return text.toString(); }
            Thread.sleep(2);
        } while (System.nanoTime() < deadline);
        fail("HTTP 未在测试时限内关闭: " + text);
        return "";
    }

    static final class Fixture implements AutoCloseable {
        final EmbeddedChannel parent = new EmbeddedChannel();
        final EmbeddedChannel child;
        final MinecraftPortMetricsEndpoint endpoint;
        int inactive;
        final List<EmbeddedChannel> additional = new ArrayList<>();

        Fixture(Supplier<String> scrape) throws Exception {
            this(scrape, 5000, 10000, 64);
        }

        Fixture(Supplier<String> scrape, long classificationMillis, long httpMillis, int limit) throws Exception {
            child = new EmbeddedChannel(new ChannelDuplexHandler() {
                @Override
                public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) {
                    io.netty.util.ReferenceCountUtil.release(message);
                    promise.setFailure(new AssertionError("HTTP 出站进入了 MC encoder"));
                }

                @Override
                public void channelInactive(ChannelHandlerContext ctx) {
                    inactive++;
                    ctx.fireChannelInactive();
                }
            });
            endpoint = new MinecraftPortMetricsEndpoint(Collections.singletonList(parent),
                    classificationMillis, httpMillis, limit);
            endpoint.start(settings(), scrape);
            parent.writeInbound(child);
            assertSame(child, parent.readInbound());
        }

        void send(String data) {
            child.writeInbound(Unpooled.copiedBuffer(data, StandardCharsets.US_ASCII));
        }

        EmbeddedChannel accept() {
            EmbeddedChannel accepted = new EmbeddedChannel();
            additional.add(accepted);
            parent.writeInbound(accepted);
            assertSame(accepted, parent.readInbound());
            return accepted;
        }

        String response() throws Exception {
            return MinecraftPortMetricsEndpointTest.response(child);
        }

        @Override
        public void close() {
            endpoint.close();
            child.finishAndReleaseAll();
            for (EmbeddedChannel accepted : additional) {
                accepted.runPendingTasks();
                accepted.finishAndReleaseAll();
            }
            parent.finishAndReleaseAll();
        }
    }

    static byte[] validHandshakeWithLengthByteG() {
        // packet id(1) + protocol(1) + host length(1) + host(65) + port(2) + next state(1) = 71。
        // 长度 VarInt 的首字节恰好是 ASCII G，但后面的 packet id 仍是零。
        ByteBuf packet = Unpooled.buffer();
        packet.writeByte(0x47).writeByte(0).writeByte(47).writeByte(65);
        packet.writeBytes((String.join("", Collections.nCopies(61, "a")) + ".com")
                .getBytes(StandardCharsets.US_ASCII));
        packet.writeShort(25565).writeByte(1);
        byte[] bytes = new byte[packet.readableBytes()];
        packet.readBytes(bytes).release();
        assertEquals(72, bytes.length);
        return bytes;
    }

    @Test
    public void fragmentedMinecraftHandshakeIsReplayedWithoutLosingLengthByte() throws Exception {
        EmbeddedChannel parent = new EmbeddedChannel();
        MinecraftPortMetricsEndpoint endpoint = new MinecraftPortMetricsEndpoint(Collections.singletonList(parent));
        EmbeddedChannel child = new EmbeddedChannel();
        try {
            endpoint.start(settings(), () -> "metric 1\n");
            parent.writeInbound(child);
            assertSame(child, parent.readInbound());
            byte[] handshake = validHandshakeWithLengthByteG();
            assertFalse(child.writeInbound(Unpooled.wrappedBuffer(new byte[] {handshake[0]})));
            assertTrue(child.writeInbound(Unpooled.wrappedBuffer(java.util.Arrays.copyOfRange(handshake, 1, handshake.length))));
            ByteBuf replay = child.readInbound();
            byte[] actual = new byte[replay.readableBytes()];
            replay.readBytes(actual);
            replay.release();
            assertArrayEquals(handshake, actual);
            endpoint.close();
            child.runPendingTasks();
            assertTrue("已识别游戏连接不能随端点关闭", child.isOpen());
            assertTrue("MC parent 不属于端点", parent.isOpen());
        } finally {
            endpoint.close();
            child.finishAndReleaseAll();
            parent.finishAndReleaseAll();
        }
    }
}
