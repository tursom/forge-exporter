package live.noumifuurinn.exporter;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.HttpServerCodec;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.*;

/** 不启动 MC，仅用真实 ServerBootstrap 的 accept/register 顺序模拟同端口原生 framing。 */
public class MinecraftPortMetricsEndpointLoopbackTest {
    @Test
    public void sameListenerServesFragmentedHttpAndGameBeforeAndAfterEndpointClose() throws Exception {
        try (Server server = new Server(); Socket existingGame = server.connect()) {
            byte[] gameBytes = MinecraftPortMetricsEndpointTest.validHandshakeWithLengthByteG();
            existingGame.getOutputStream().write(gameBytes);
            assertArrayEquals(gameBytes, readExactly(existingGame.getInputStream(), gameBytes.length));
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "loopback_metric 7\n");
            try (Socket newGame = server.connect(); Socket http = server.connect()) {
                newGame.getOutputStream().write(0x47);
                newGame.getOutputStream().flush();
                newGame.getOutputStream().write(Arrays.copyOfRange(gameBytes, 1, gameBytes.length));
                assertArrayEquals(gameBytes, readExactly(newGame.getInputStream(), gameBytes.length));
                write(http, "G");
                write(http, "E");
                write(http, "T /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n");
                String response = new String(readAll(http.getInputStream()), StandardCharsets.UTF_8);
                assertTrue(response, response.startsWith("HTTP/1.1 200"));
                assertTrue(response, response.endsWith("\r\n\r\nloopback_metric 7\n"));
                assertEquals("HTTP 不得进入 MC framing", gameBytes.length * 2, server.gameBytes.get());
                await(() -> server.inactive.get() >= 1);
                assertTrue("vanilla 仍须收到 HTTP channelActive", server.active.get() >= 3);
                assertEquals("parent 必须在 child 注册之前拦截", 0, server.registeredAtAccept.get());
                server.endpoint.close();
                server.parent.eventLoop().submit(() -> { }).sync();
                assertTrue(server.parent.isActive());
                for (Socket game : new Socket[] {existingGame, newGame}) {
                    game.getOutputStream().write(gameBytes);
                    assertArrayEquals(gameBytes, readExactly(game.getInputStream(), gameBytes.length));
                }
            }
            assertEquals(gameBytes.length * 4, server.gameBytes.get());
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "new_generation\n");
            try (Socket restarted = server.connect()) {
                write(restarted, "GET /metrics HTTP/1.1\r\n\r\n");
                assertTrue(new String(readAll(restarted.getInputStream()), StandardCharsets.UTF_8)
                        .endsWith("\r\n\r\nnew_generation\n"));
            }
        }
    }

    @Test
    public void sixtyFourPartialHttpHeadersDoNotRejectTheNextGameButRejectHttpOverflow() throws Exception {
        List<Socket> slowHttp = new ArrayList<>();
        try (Server server = new Server()) {
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "unused");
            try {
                for (int i = 0; i < 64; i++) {
                    Socket socket = server.connect();
                    slowHttp.add(socket);
                    write(socket, "GET /metrics HTTP/1.1\r\nHost: ");
                }
                // Wait for classification, not merely accept, before testing the full quota.
                await(() -> server.accepted.size() == 64 && server.accepted.stream()
                        .allMatch(channel -> channel.isActive()
                                && channel.pipeline().get(HttpServerCodec.class) != null));
                try (Socket game = server.connect()) {
                    byte[] handshake = MinecraftPortMetricsEndpointTest.validHandshakeWithLengthByteG();
                    game.getOutputStream().write(handshake);
                    assertArrayEquals(handshake, readExactly(game.getInputStream(), handshake.length));
                    try (Socket overflow = server.connect()) {
                        write(overflow, "GET /metrics HTTP/1.1\r\n\r\n");
                        String response = new String(readAll(overflow.getInputStream()), StandardCharsets.US_ASCII);
                        assertTrue(response, response.isEmpty() || response.startsWith("HTTP/1.1 503"));
                    }
                    assertEquals("Only game bytes may reach Minecraft", handshake.length, server.gameBytes.get());
                    assertEquals("All 64 HTTP requests must still be open", 65,
                            server.accepted.stream().filter(Channel::isActive).count());
                    server.endpoint.close();
                    for (Socket socket : slowHttp) {
                        assertEquals(-1, socket.getInputStream().read());
                    }
                    game.getOutputStream().write(handshake);
                    assertArrayEquals(handshake, readExactly(game.getInputStream(), handshake.length));
                    assertTrue(server.parent.isActive());
                }
                await(() -> server.inactive.get() == 66);
                assertTrue(server.accepted.stream().noneMatch(Channel::isOpen));
            } finally {
                for (Socket socket : slowHttp) { socket.close(); }
            }
        }
    }

    @Test
    public void gzipRoundTripsAndHeadReportsTheCompressedGetLength() throws Exception {
        String metrics = "unicode_label{value=\"世界\"} 42\n";
        try (Server server = new Server()) {
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> metrics);
            byte[] compressed;
            try (Socket get = server.connect()) {
                write(get, "GET /metrics HTTP/1.1\r\nAccept-Encoding: br, gzip;q=0.8\r\n\r\n");
                byte[] response = readAll(get.getInputStream());
                int bodyOffset = bodyOffset(response);
                String headers = new String(response, 0, bodyOffset, StandardCharsets.US_ASCII);
                assertTrue(headers, headers.contains("content-encoding: gzip\r\n"));
                compressed = Arrays.copyOfRange(response, bodyOffset, response.length);
                assertTrue(headers, headers.contains("content-length: " + compressed.length + "\r\n"));
                try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                    assertEquals(metrics, new String(readAll(gzip), StandardCharsets.UTF_8));
                }
            }
            try (Socket head = server.connect()) {
                write(head, "HEAD /metrics HTTP/1.1\r\nAccept-Encoding: gzip\r\n\r\n");
                String response = new String(readAll(head.getInputStream()), StandardCharsets.US_ASCII);
                assertTrue(response, response.contains("content-length: " + compressed.length + "\r\n"));
                assertTrue(response, response.contains("content-encoding: gzip\r\n"));
                assertTrue(response, response.endsWith("\r\n\r\n"));
            }
            try (Socket identity = server.connect()) {
                write(identity, "GET /metrics HTTP/1.1\r\nAccept-Encoding: *;q=1, gzip;q=0\r\n\r\n");
                String response = new String(readAll(identity.getInputStream()), StandardCharsets.UTF_8);
                assertFalse(response, response.contains("content-encoding: gzip"));
                assertTrue(response, response.endsWith("\r\n\r\n" + metrics));
            }
            assertEquals(0, server.gameBytes.get());
        }
    }

    @Test
    public void closeDoesNotWaitForBusyEventLoopOrUncooperativeScrape() throws Exception {
        CountDownLatch workerEntered = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        CountDownLatch workerExited = new CountDownLatch(1);
        CountDownLatch loopEntered = new CountDownLatch(1);
        CountDownLatch releaseLoop = new CountDownLatch(1);
        try (Server server = new Server()) {
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> {
                workerEntered.countDown();
                // 模拟采集暂时不响应中断；close 仍必须立即返回，而非等待采集完成。
                awaitIgnoringInterrupts(releaseWorker);
                workerExited.countDown();
                return "stale_generation";
            });
            try (Socket http = server.connect(); Socket pending = server.connect(); Socket game = server.connect()) {
                write(http, "GET /metrics HTTP/1.1\r\n\r\n");
                write(pending, "GE");
                game.getOutputStream().write(new byte[] {1, 0});
                assertArrayEquals(new byte[] {1, 0}, readExactly(game.getInputStream(), 2));
                assertTrue(workerEntered.await(2, TimeUnit.SECONDS));
                server.children.next().execute(() -> {
                    loopEntered.countDown();
                    awaitIgnoringInterrupts(releaseLoop);
                });
                assertTrue(loopEntered.await(2, TimeUnit.SECONDS));
                long before = System.nanoTime();
                server.endpoint.close();
                assertTrue("close 不得等待 MC eventloop 或采集", System.nanoTime() - before < TimeUnit.MILLISECONDS.toNanos(500));
                assertEquals(1, workerExited.getCount());
                releaseLoop.countDown();
                assertEquals(-1, http.getInputStream().read());
                assertEquals(-1, pending.getInputStream().read());
                game.getOutputStream().write(new byte[] {2, 0});
                assertArrayEquals(new byte[] {2, 0}, readExactly(game.getInputStream(), 2));
                assertTrue(server.parent.isOpen());
                assertFalse(server.children.isShuttingDown());
                assertFalse(server.boss.isShuttingDown());
                server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "fresh_generation");
                try (Socket fresh = server.connect()) {
                    write(fresh, "GET /metrics HTTP/1.1\r\n\r\n");
                    assertTrue(new String(readAll(fresh.getInputStream()), StandardCharsets.UTF_8).endsWith("fresh_generation"));
                }
                releaseWorker.countDown();
                assertTrue(workerExited.await(2, TimeUnit.SECONDS));
            } finally {
                releaseLoop.countDown();
                releaseWorker.countDown();
            }
        }
    }

    @Test
    public void interruptedStartCannotInstallAParentHandlerAfterRollback() throws Exception {
        CountDownLatch loopEntered = new CountDownLatch(1);
        CountDownLatch releaseLoop = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (Server server = new Server()) {
            int originalHandlers = server.parent.pipeline().toMap().size();
            server.parent.eventLoop().execute(() -> {
                loopEntered.countDown();
                awaitIgnoringInterrupts(releaseLoop);
            });
            assertTrue(loopEntered.await(2, TimeUnit.SECONDS));
            Thread starter = new Thread(() -> {
                try { server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "wrong"); }
                catch (Throwable expected) { failure.set(expected); }
            }, "test-interrupted-start");
            starter.start();
            try {
                await(() -> starter.getState() == Thread.State.WAITING
                        || starter.getState() == Thread.State.TIMED_WAITING);
                starter.interrupt();
                starter.join(2000);
                assertFalse(starter.isAlive());
                assertTrue(String.valueOf(failure.get()), failure.get() instanceof InterruptedException);
                releaseLoop.countDown();
                server.parent.eventLoop().submit(() -> { }).sync();
                assertEquals("回滚后不能再安装本轮 parent handler", originalHandlers, server.parent.pipeline().toMap().size());
                assertTrue(server.parent.isActive());
                server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "recovered");
                try (Socket socket = server.connect()) {
                    write(socket, "GET /metrics HTTP/1.1\r\n\r\n");
                    assertTrue(new String(readAll(socket.getInputStream()), StandardCharsets.UTF_8).endsWith("recovered"));
                }
            } finally {
                releaseLoop.countDown();
                starter.interrupt();
                starter.join(2000);
            }
        }
    }

    /** boss loop 被第三方阻塞时，不能把整个游戏启动/重载线程无限挂住。 */
    @Test
    public void stalledParentLoopTimesOutAndLateInstallationIsRolledBack() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (Server server = new Server(100, 220)) {
            int original = server.parent.pipeline().toMap().size();
            server.parent.eventLoop().execute(() -> {
                entered.countDown();
                awaitIgnoringInterrupts(release);
            });
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            Thread starter = new Thread(() -> {
                try { server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "wrong"); }
                catch (Throwable expected) { failure.set(expected); }
            });
            starter.start();
            try {
                starter.join(1500);
                assertFalse("start 必须有界返回", starter.isAlive());
                assertTrue(String.valueOf(failure.get()), failure.get() instanceof java.util.concurrent.TimeoutException);
                release.countDown();
                server.parent.eventLoop().submit(() -> { }).sync();
                assertEquals(original, server.parent.pipeline().toMap().size());
                assertTrue(server.parent.isActive());
            } finally {
                release.countDown();
                starter.interrupt();
                starter.join(2000);
            }
        }
    }

    @Test
    public void realLoopbackEnforcesClassificationAndWholeHttpDeadlines() throws Exception {
        try (Server server = new Server(100, 220)) {
            server.endpoint.start(MinecraftPortMetricsEndpointTest.settings(), () -> "unused");
            try (Socket pending = server.connect()) {
                write(pending, "GE");
                assertEquals(-1, pending.getInputStream().read());
            }
            try (Socket header = server.connect()) {
                write(header, "GET /metrics HTTP/1.1\r\nHost: ");
                assertEquals(-1, header.getInputStream().read());
            }
            assertEquals(0, server.gameBytes.get());
            assertTrue(server.parent.isActive());
        }
    }

    private static final class Server implements AutoCloseable {
        final NioEventLoopGroup boss = new NioEventLoopGroup(1);
        final NioEventLoopGroup children = new NioEventLoopGroup(1);
        final List<Channel> accepted = new CopyOnWriteArrayList<>();
        final AtomicInteger gameBytes = new AtomicInteger();
        final AtomicInteger active = new AtomicInteger();
        final AtomicInteger inactive = new AtomicInteger();
        final AtomicInteger registeredAtAccept = new AtomicInteger();
        final Channel parent;
        final MinecraftPortMetricsEndpoint endpoint;

        Server() throws Exception {
            this(5000, 10000);
        }

        Server(long classificationMillis, long httpMillis) throws Exception {
            parent = new ServerBootstrap().group(boss, children).channel(NioServerSocketChannel.class)
                    .handler(new ChannelInboundHandlerAdapter() {
                        @Override
                        public void channelRead(ChannelHandlerContext ctx, Object message) {
                            if (((Channel) message).isRegistered()) { registeredAtAccept.incrementAndGet(); }
                            ctx.fireChannelRead(message);
                        }
                    })
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel channel) {
                            accepted.add(channel);
                            channel.pipeline().addLast("unrelated-native-framing-name", new ByteToMessageDecoder() {
                                @Override
                                protected void decode(ChannelHandlerContext ctx, ByteBuf buffer, List<Object> output) {
                                    gameBytes.addAndGet(buffer.readableBytes());
                                    output.add(buffer.readRetainedSlice(buffer.readableBytes()));
                                }
                            });
                            channel.pipeline().addLast(new ChannelInboundHandlerAdapter() {
                                @Override
                                public void channelRead(ChannelHandlerContext ctx, Object message) {
                                    ctx.writeAndFlush(message);
                                }

                                @Override
                                public void channelActive(ChannelHandlerContext ctx) {
                                    active.incrementAndGet();
                                    ctx.fireChannelActive();
                                }

                                @Override
                                public void channelInactive(ChannelHandlerContext ctx) {
                                    inactive.incrementAndGet();
                                    ctx.fireChannelInactive();
                                }
                            });
                        }
                    }).bind("127.0.0.1", 0).sync().channel();
            endpoint = new MinecraftPortMetricsEndpoint(Collections.singletonList(parent), classificationMillis, httpMillis, 64);
        }

        Socket connect() throws IOException {
            Socket socket = new Socket();
            socket.connect((InetSocketAddress) parent.localAddress(), 2000);
            socket.setSoTimeout(3000);
            socket.setTcpNoDelay(true);
            return socket;
        }

        @Override
        public void close() throws Exception {
            endpoint.close();
            for (Channel channel : accepted) { channel.close().sync(); }
            parent.close().sync();
            children.shutdownGracefully(0, 2, TimeUnit.SECONDS).sync();
            boss.shutdownGracefully(0, 2, TimeUnit.SECONDS).sync();
        }
    }

    private static void write(Socket socket, String text) throws IOException {
        socket.getOutputStream().write(text.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
    }

    private static byte[] readExactly(InputStream input, int count) throws IOException {
        byte[] bytes = new byte[count];
        int offset = 0;
        while (offset < count) {
            int read = input.read(bytes, offset, count - offset);
            if (read < 0) { throw new IOException("Unexpected EOF"); }
            offset += read;
        }
        return bytes;
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = input.read(buffer)) >= 0) { output.write(buffer, 0, count); }
        return output.toByteArray();
    }

    private static int bodyOffset(byte[] response) {
        String text = new String(response, StandardCharsets.ISO_8859_1);
        int index = text.indexOf("\r\n\r\n");
        assertTrue(text, index >= 0);
        return index + 4;
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) { Thread.sleep(2); }
        assertTrue(condition.getAsBoolean());
    }

    private static void awaitIgnoringInterrupts(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try { latch.await(); break; }
            catch (InterruptedException stop) { interrupted = true; }
        }
        if (interrupted) { Thread.currentThread().interrupt(); }
    }
}
