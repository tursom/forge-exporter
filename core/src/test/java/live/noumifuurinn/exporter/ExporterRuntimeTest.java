package live.noumifuurinn.exporter;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.Assert.*;

/**
 * 通过运行时公开入口和真实 Prometheus 文本验证跨版本核心契约，不需要启动游戏服务端。
 * 时间相关测试注入 AtomicLong 纳秒时钟，精确推进到边界而不等待真实五分钟；
 * 临时目录提供可控文件大小，FakeEndpoint 隔离传输生命周期，HTTP 用例另用真实回环端口。
 */
public class ExporterRuntimeTest {
    // 配置键与独立开关测试中的代表性指标按位置对应，覆盖当前全部指标类别。
    private static final String[] KEYS = {"processor", "gc", "entities", "loadedChunks", "memory",
            "playerOnline", "playersWorld", "threads", "tickDurationAverage", "tickDurationMax",
            "tickDurationMedian", "tickDurationMin", "tps", "worldSize"};
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    /** 统一测试前缀和公共标签；真实 HTTP 使用回环地址及临时端口，减少外部环境依赖。 */
    private ExporterSettings settings(boolean http, Map<String, Boolean> meters) {
        return new ExporterSettings("mc.", Collections.singletonMap("server", "test"), meters,
                http, "127.0.0.1", 0, "");
    }

    /** 先显式关闭所有已知指标，再打开目标项，避免默认启用规则干扰场景隔离。 */
    private Map<String, Boolean> only(String... enabled) {
        Map<String, Boolean> result = new HashMap<>();
        for (String key : KEYS) { result.put(key, false); }
        for (String key : enabled) { result.put(key, true); }
        return result;
    }

    /** 固定命名空间、区块数和玩家数，仅暴露各测试需要改变的世界属性。 */
    private WorldSnapshot world(String name, int entities, Path path) {
        return new WorldSnapshot("minecraft", name, entities, 12, 2, path);
    }

    /**
     * 读取指定指标的首个样本数值，兼容带标签与无标签格式；用于只关心单个数值的断言。
     * 不用于辨别同名多标签序列，标签及转义行为由相应测试直接检查文本。
     */
    private static double value(String scrape, String name) {
        for (String line : scrape.split("\n")) {
            if (line.startsWith(name + "{") || line.startsWith(name + " ")) {
                return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
            }
        }
        throw new AssertionError("Missing " + name + " in:\n" + scrape);
    }

    /** 验证旧指标名称、公共及业务标签、字节口径，并确保 tick 纳秒值未被转换成秒。 */
    @Test public void preservesNamesTagsAndUnits() throws Exception {
        Path path = temporary.newFolder().toPath();
        Files.write(path.resolve("region"), new byte[123]);
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Alex");
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, Collections.emptyMap()))) {
            runtime.start();
            runtime.update(Collections.singletonList(world("overworld", 7, path)), Collections.singletonList(player));
            for (int i = 0; i < 100; i++) { runtime.tick(1_234_567); }
            String scrape = runtime.scrape();
            assertTrue(scrape.contains("mc_entities{mod=\"minecraft\",server=\"test\",world=\"overworld\"} 7.0"));
            assertEquals(12, value(scrape, "mc_loaded_chunks"), 0);
            assertEquals(2, value(scrape, "mc_players_world"), 0);
            assertEquals(123, value(scrape, "mc_world_size"), 0);
            assertTrue(scrape.contains("mc_player_online{name=\"Alex\",server=\"test\",uid=\"" + player.getId() + "\"} 1.0"));
            assertEquals(1_234_567, value(scrape, "mc_tick_duration_average"), 0);
            assertFalse(scrape.contains("tick_duration_average_seconds"));
            assertTrue(scrape.contains("mc_jvm_memory_used_bytes{"));
            assertTrue(scrape.contains("mc_jvm_memory_committed_bytes{"));
            assertTrue(scrape.contains("mc_jvm_memory_max_bytes{"));
            assertTrue(scrape.contains("area=\"heap\""));
            assertTrue(scrape.contains("mc_jvm_buffer_memory_used_bytes{"));
            assertTrue(scrape.contains("mc_jvm_threads_live_threads{"));
            assertTrue(scrape.contains("mc_system_cpu_count{"));
            assertTrue(scrape.contains("mc_jvm_gc_memory_allocated_bytes_total{"));
        }
    }

    /** 逐项单独启用指标并排除其他类别，最后验证全部关闭时没有多余序列。 */
    @Test public void everyMeterKeyCanBeIndependentlyEnabled() throws Exception {
        String[] names = {"mc_system_cpu_count", "mc_jvm_gc_memory_allocated_bytes_total", "mc_entities",
                "mc_loaded_chunks", "mc_jvm_memory_used_bytes", "mc_player_online", "mc_players_world",
                "mc_jvm_threads_live_threads", "mc_tick_duration_average", "mc_tick_duration_max",
                "mc_tick_duration_median", "mc_tick_duration_min", "mc_tps", "mc_world_size"};
        Path path = temporary.newFolder().toPath();
        for (int selected = 0; selected < KEYS.length; selected++) {
            try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only(KEYS[selected])))) {
                runtime.start();
                runtime.update(Collections.singletonList(world("overworld", 7, path)),
                        Collections.singletonList(new PlayerSnapshot(UUID.randomUUID(), "Alex")));
                String scrape = runtime.scrape();
                for (int other = 0; other < names.length; other++) {
                    assertEquals(KEYS[selected] + " / " + names[other], selected == other,
                            scrape.contains(names[other] + "{"));
                }
            }
        }
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only()))) {
            runtime.start();
            assertEquals("", runtime.scrape());
        }
    }

    /** 修改原始映射和列表验证防御性复制，同时检查只读视图、默认开关和标签转义。 */
    @Test public void settingsAndSnapshotsAreDetachedFromInput() throws Exception {
        Map<String, String> tags = new HashMap<>();
        tags.put("region", "a\"b\\c\nd");
        Map<String, Boolean> meters = only("entities");
        ExporterSettings settings = new ExporterSettings("custom.", tags, meters, false, "localhost", 0, "");
        tags.clear();
        meters.put("entities", false);
        assertTrue(settings.isMeterEnabled("entities"));
        assertTrue(settings.isMeterEnabled("unknown"));
        try {
            settings.getTags().put("x", "y");
            fail("mutable tags");
        } catch (UnsupportedOperationException expected) { }
        try {
            settings.getMeters().clear();
            fail("mutable meters");
        } catch (UnsupportedOperationException expected) { }
        try (ExporterRuntime runtime = new ExporterRuntime(settings)) {
            runtime.start();
            List<WorldSnapshot> worlds = new ArrayList<>();
            worlds.add(world("overworld", 4, temporary.newFolder().toPath()));
            runtime.update(worlds, Collections.emptyList());
            worlds.clear();
            String scrape = runtime.scrape();
            assertEquals(4, value(scrape, "custom_entities"), 0);
            assertTrue(scrape.contains("region=\"a\\\"b\\\\c\\nd\""));
            assertFalse(scrape.contains("mc_entities"));
        }
    }

    /** 验证世界增删与快照替换；更新后再写文件，证明目录大小是在抓取时读取而非快照时缓存。 */
    @Test public void worldsAreUpdatedAddedAndRemovedAndSizeIsReadOnScrape() throws Exception {
        Path path = temporary.newFolder().toPath();
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("entities", "worldSize")))) {
            runtime.start();
            runtime.update(Arrays.asList(world("overworld", 1, path), world("the_nether", 2, path)), Collections.emptyList());
            assertTrue(runtime.scrape().contains("world=\"the_nether\""));
            runtime.update(Collections.singletonList(world("overworld", 9, path)), Collections.emptyList());
            Files.write(path.resolve("new-region"), new byte[17]);
            String scrape = runtime.scrape();
            assertFalse(scrape.contains("the_nether"));
            assertEquals(9, value(scrape, "mc_entities"), 0);
            assertEquals(17, value(scrape, "mc_world_size"), 0);
            runtime.update(Collections.emptyList(), Collections.emptyList());
            assertEquals("", runtime.scrape());
        }
    }

    /**
     * 通过周期快照模拟断线、重连和再次断线，验证保留期以最近一次真实断线为起点。
     * 在到期前一纳秒和到期时分别断言，并确认长期在线玩家不会过期。
     */
    @Test public void offlinePlayersExpireFiveMinutesAfterMostRecentDisconnect() throws Exception {
        AtomicLong now = new AtomicLong();
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Alex");
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("playerOnline")), new FakeEndpoint(), now::get)) {
            runtime.start();
            runtime.update(Collections.emptyList(), Collections.singletonList(player));
            assertEquals(1, value(runtime.scrape(), "mc_player_online"), 0);
            runtime.update(Collections.emptyList(), Collections.emptyList());
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.set(TimeUnit.MINUTES.toNanos(4));
            runtime.update(Collections.emptyList(), Collections.singletonList(player));
            runtime.update(Collections.emptyList(), Collections.emptyList());
            now.set(TimeUnit.MINUTES.toNanos(5));
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.set(TimeUnit.MINUTES.toNanos(9) - 1);
            runtime.update(Collections.emptyList(), Collections.emptyList());
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.incrementAndGet();
            assertFalse(runtime.scrape().contains("mc_player_online"));
            runtime.update(Collections.emptyList(), Collections.singletonList(player));
            now.set(TimeUnit.DAYS.toNanos(1));
            assertEquals(1, value(runtime.scrape(), "mc_player_online"), 0);
        }
    }

    /** 不调用周期更新，仅用加入和离开事件模拟二十毫秒会话，验证抓取仍能观察并清理离线值。 */
    @Test public void shortPlayerSessionIsRetainedWithoutPeriodicUpdate() throws Exception {
        AtomicLong now = new AtomicLong();
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Alex");
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("playerOnline")), new FakeEndpoint(), now::get)) {
            runtime.start();
            runtime.playerJoined(player);
            assertEquals(1, value(runtime.scrape(), "mc_player_online"), 0);
            now.set(TimeUnit.MILLISECONDS.toNanos(20));
            runtime.playerLeft(player.getId());
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.addAndGet(TimeUnit.MINUTES.toNanos(5) - 1);
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.incrementAndGet();
            assertEquals("", runtime.scrape());
        }
    }

    /** 重复事件及重复列表元素不产生额外序列，未知离线玩家不建档，重复离线不刷新保留期。 */
    @Test public void duplicatePlayerEventsAndSnapshotsReuseMembershipWithoutExtendingRetention() throws Exception {
        AtomicLong now = new AtomicLong();
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Alex");
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("playerOnline")), new FakeEndpoint(), now::get)) {
            runtime.start();
            runtime.playerLeft(UUID.randomUUID());
            assertEquals("", runtime.scrape());
            runtime.playerJoined(player);
            String joined = runtime.scrape();
            runtime.playerJoined(player);
            runtime.update(Collections.emptyList(), Arrays.asList(player, player));
            assertEquals(joined, runtime.scrape());
            runtime.playerLeft(player.getId());
            now.set(TimeUnit.MINUTES.toNanos(4));
            runtime.playerLeft(player.getId());
            runtime.update(Collections.emptyList(), Collections.emptyList());
            now.set(TimeUnit.MINUTES.toNanos(5));
            assertEquals("", runtime.scrape());
        }
    }

    /** 同一 UUID 改名重连应删除旧名称序列；再次离线重新计时，过期后仍可重新加入。 */
    @Test public void playerEventReconnectAndRenameReplaceOldState() throws Exception {
        AtomicLong now = new AtomicLong();
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Old");
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("playerOnline")), new FakeEndpoint(), now::get)) {
            runtime.start();
            runtime.update(Collections.emptyList(), Collections.singletonList(player));
            runtime.playerLeft(player.getId());
            now.set(TimeUnit.MINUTES.toNanos(4));
            runtime.playerJoined(new PlayerSnapshot(player.getId(), "New"));
            assertFalse(runtime.scrape().contains("name=\"Old\""));
            assertEquals(1, value(runtime.scrape(), "mc_player_online"), 0);
            runtime.update(Collections.emptyList(), Collections.emptyList());
            now.set(TimeUnit.MINUTES.toNanos(5));
            assertEquals(0, value(runtime.scrape(), "mc_player_online"), 0);
            now.set(TimeUnit.MINUTES.toNanos(9));
            assertEquals("", runtime.scrape());
            runtime.playerJoined(player);
            now.set(TimeUnit.DAYS.toNanos(1));
            assertEquals(1, value(runtime.scrape(), "mc_player_online"), 0);
        }
    }

    /** 同时检查指标禁用、启动前、关闭后及重启场景，并直接覆盖已关闭内部状态的事件防护。 */
    @Test public void playerEventsRespectDisabledAndInactiveLifecycles() throws Exception {
        PlayerSnapshot player = new PlayerSnapshot(UUID.randomUUID(), "Alex");
        for (Map<String, Boolean> meters : Arrays.asList(only(), only("playerOnline"))) {
            try (ExporterRuntime runtime = new ExporterRuntime(settings(false, meters))) {
                runtime.playerJoined(player);
                runtime.playerLeft(player.getId());
                runtime.start();
                assertEquals("", runtime.scrape());
                runtime.playerJoined(player);
                runtime.playerLeft(player.getId());
                if (!meters.get("playerOnline")) { assertEquals("", runtime.scrape()); }
                runtime.close();
                runtime.playerJoined(player);
                runtime.playerLeft(player.getId());
                assertEquals("", runtime.scrape());
                runtime.start();
                assertEquals("", runtime.scrape());
            }
        }
        try (MonitoringState state = new MonitoringState(settings(false, only("playerOnline")), System::nanoTime)) {
            state.start();
            state.close();
            state.playerJoined(player);
            state.playerLeft(player.getId());
            assertEquals("", state.scrape());
        }
    }

    /** 多次重启后只应导出 GC 指标，预加载 Timer 的临时序列不得残留；不主动触发真实 GC。 */
    @Test public void gcTimerWarmupDoesNotLeakSeriesAcrossRestarts() throws Exception {
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("gc")))) {
            for (int i = 0; i < 3; i++) {
                runtime.start();
                String scrape = runtime.scrape();
                assertTrue(scrape.contains("mc_jvm_gc_memory_allocated_bytes_total{"));
                assertFalse(scrape.contains("warmup"));
                assertFalse(scrape.contains("example"));
                for (String line : scrape.split("\n")) {
                    if (!line.isEmpty() && !line.startsWith("#")) {
                        assertTrue("Unexpected non-GC series: " + line, line.startsWith("mc_jvm_gc_"));
                    }
                }
                runtime.close();
            }
        }
    }

    /** 改名玩家删除旧标签，另一个从快照缺席的玩家仍以离线值保留，避免混淆这两种移除语义。 */
    @Test public void playerRenameAndMultiplePlayersDoNotLeakOldSeries() throws Exception {
        UUID id = UUID.randomUUID();
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("playerOnline")))) {
            runtime.start();
            runtime.update(Collections.emptyList(), Arrays.asList(new PlayerSnapshot(id, "Old"),
                    new PlayerSnapshot(UUID.randomUUID(), "Other")));
            runtime.update(Collections.emptyList(), Collections.singletonList(new PlayerSnapshot(id, "New")));
            String scrape = runtime.scrape();
            assertFalse(scrape.contains("name=\"Old\""));
            assertTrue(scrape.contains("name=\"New\""));
            assertTrue(scrape.contains("name=\"Other\""));
            assertTrue(scrape.contains("} 0.0"));
        }
    }

    /** 覆盖启动零窗口、整数均值、上中位数及环形覆盖，并用 long 最大值检查求均值的溢出防护。 */
    @Test public void tickStatisticsUseHundredTickWindowAndUpperMedian() throws Exception {
        AtomicLong now = new AtomicLong();
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false,
                only("tickDurationAverage", "tickDurationMax", "tickDurationMedian", "tickDurationMin")),
                new FakeEndpoint(), now::get)) {
            runtime.start();
            assertEquals(0, value(runtime.scrape(), "mc_tick_duration_max"), 0);
            for (int i = 1; i <= 100; i++) { runtime.tick(i); }
            String scrape = runtime.scrape();
            assertEquals(50, value(scrape, "mc_tick_duration_average"), 0);
            assertEquals(100, value(scrape, "mc_tick_duration_max"), 0);
            assertEquals(51, value(scrape, "mc_tick_duration_median"), 0);
            assertEquals(1, value(scrape, "mc_tick_duration_min"), 0);
            runtime.tick(101);
            assertEquals(2, value(runtime.scrape(), "mc_tick_duration_min"), 0);
            for (int i = 0; i < 100; i++) { runtime.tick(Long.MAX_VALUE); }
            assertEquals((double) Long.MAX_VALUE, value(runtime.scrape(), "mc_tick_duration_average"), 0);
        }
    }

    /**
     * 固定 tick 耗时但独立推进时钟，证明 TPS 来自经过时间；先生成一个 10 TPS 样本，
     * 再逐步写入十个 20 TPS 样本，核对启动默认值、有效样本平均和旧样本被覆盖的边界。
     */
    @Test public void tpsUsesElapsedTimeEveryFortyTicksAndLastTenSamples() throws Exception {
        AtomicLong now = new AtomicLong();
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("tps")), new FakeEndpoint(), now::get)) {
            runtime.start();
            assertEquals(20, value(runtime.scrape(), "mc_tps"), 0);
            for (int i = 0; i < 40; i++) {
                now.addAndGet(TimeUnit.MILLISECONDS.toNanos(100));
                runtime.tick(1);
            }
            assertEquals(10, value(runtime.scrape(), "mc_tps"), 0);
            for (int sample = 0; sample < 10; sample++) {
                for (int tick = 0; tick < 40; tick++) {
                    now.addAndGet(TimeUnit.MILLISECONDS.toNanos(50));
                    runtime.tick(1);
                }
                double expected = sample < 9 ? (10 + 20.0 * (sample + 1)) / (sample + 2) : 20;
                assertEquals(expected, value(runtime.scrape(), "mc_tps"), 0.00001);
            }
        }
    }

    /** 验证重复启动和关闭只操作端点一次，旧回调关闭后返回空值，重启不继承世界或 tick 窗口。 */
    @Test public void lifecycleIsIdempotentAndRestartHasFreshMeters() throws Exception {
        FakeEndpoint endpoint = new FakeEndpoint();
        ExporterRuntime runtime = new ExporterRuntime(settings(true, only("entities", "tickDurationMax")), endpoint);
        assertEquals("", runtime.scrape());
        runtime.close();
        runtime.start();
        runtime.start();
        runtime.tick(900);
        runtime.update(Collections.singletonList(world("overworld", 1, temporary.newFolder().toPath())), Collections.emptyList());
        assertEquals(1, endpoint.starts);
        Supplier<String> previousScrape = endpoint.scrape;
        runtime.close();
        runtime.close();
        runtime.tick(1000);
        assertEquals("", runtime.scrape());
        assertEquals("", previousScrape.get());
        assertEquals(1, endpoint.closes);
        runtime.start();
        assertEquals(2, endpoint.starts);
        assertEquals(0, value(runtime.scrape(), "mc_tick_duration_max"), 0);
        assertFalse(runtime.scrape().contains("mc_entities"));
        runtime.close();
        assertEquals(2, endpoint.closes);
    }

    /** 关闭 HTTP 只跳过端点生命周期，内部注册表仍可直接抓取。 */
    @Test public void disabledHttpDoesNotStartOrCloseInjectedTransport() throws Exception {
        FakeEndpoint endpoint = new FakeEndpoint();
        try (ExporterRuntime runtime = new ExporterRuntime(settings(false, only("tps")), endpoint)) {
            runtime.start();
            assertEquals(20, value(runtime.scrape(), "mc_tps"), 0);
        }
        assertEquals(0, endpoint.starts);
        assertEquals(0, endpoint.closes);
    }

    /** 注入启动和关闭异常，检查旧采集回调及运行时均已失效，并能在取消故障后重新启动。 */
    @Test public void failedStartAndFailedCloseStillReleaseMonitoringState() throws Exception {
        FakeEndpoint endpoint = new FakeEndpoint();
        endpoint.failStart = true;
        ExporterRuntime runtime = new ExporterRuntime(settings(true, Collections.emptyMap()), endpoint);
        try {
            runtime.start();
            fail("expected startup failure");
        } catch (Exception expected) {
            assertEquals("start", expected.getMessage());
        }
        assertEquals(1, endpoint.closes);
        assertEquals("", runtime.scrape());
        assertEquals("", endpoint.scrape.get());
        endpoint.failStart = false;
        runtime.start();
        endpoint.failClose = true;
        try {
            runtime.close();
            fail("expected close failure");
        } catch (Exception expected) {
            assertEquals("close", expected.getMessage());
        }
        assertEquals("", endpoint.scrape.get());
        assertEquals("", runtime.scrape());
        endpoint.failClose = false;
        runtime.start();
        runtime.close();
    }

    /**
     * 用真实 HTTP 验证精确路径、允许查询参数及响应格式；关闭后重新绑定原地址检查端口释放，
     * 随后验证重启及工作线程最终退出。此处给线程退出留出调度时间，不要求 close 同步等待。
     */
    @Test public void httpServesOnlyExactMetricsPathAndReleasesPort() throws Exception {
        HttpMetricsEndpoint endpoint = new HttpMetricsEndpoint();
        ExporterRuntime runtime = new ExporterRuntime(settings(true, only("tps")), endpoint);
        try {
            runtime.start();
            InetSocketAddress address = endpoint.getAddress();
            HttpURLConnection metrics = request(address, "/metrics?query=1");
            try {
                assertEquals(200, metrics.getResponseCode());
                assertEquals("text/plain; version=0.0.4; charset=utf-8", metrics.getContentType());
                assertEquals(20, value(readBody(metrics), "mc_tps"), 0);
            } finally { metrics.disconnect(); }
            for (String path : Arrays.asList("/", "/metrics/", "/metrics-extra")) {
                HttpURLConnection missing = request(address, path);
                try { assertEquals(404, missing.getResponseCode()); } finally { missing.disconnect(); }
            }
            runtime.close();
            assertNull(endpoint.getAddress());
            try (ServerSocket socket = new ServerSocket()) {
                socket.setReuseAddress(true);
                socket.bind(address);
            }
            runtime.start();
            HttpURLConnection restarted = request(endpoint.getAddress(), "/metrics");
            try { assertEquals(200, restarted.getResponseCode()); } finally { restarted.disconnect(); }
        } finally { runtime.close(); }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (httpThreadAlive() && System.nanoTime() < deadline) { Thread.sleep(10); }
        assertFalse("HTTP executor thread leaked", httpThreadAlive());
    }

    /** 先用真实 ServerSocket 占住端口制造绑定失败，再释放端口验证同一运行时能无残留地重试。 */
    @Test public void httpBindFailureCanBeRetriedAfterPortIsReleased() throws Exception {
        HttpMetricsEndpoint endpoint = new HttpMetricsEndpoint();
        try (ServerSocket occupied = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            ExporterSettings settings = new ExporterSettings("mc.", Collections.emptyMap(), only("tps"),
                    true, "127.0.0.1", occupied.getLocalPort(), "");
            try (ExporterRuntime runtime = new ExporterRuntime(settings, endpoint)) {
                try {
                    runtime.start();
                    fail("expected occupied port failure");
                } catch (java.net.BindException expected) { }
                assertNull(endpoint.getAddress());
                assertEquals("", runtime.scrape());
                occupied.close();
                runtime.start();
                HttpURLConnection metrics = request(endpoint.getAddress(), "/metrics");
                try { assertEquals(200, metrics.getResponseCode()); } finally { metrics.disconnect(); }
            }
        }
    }

    /** 默认 TCP 端点必须拒绝 Unix socket 配置，注入端点则应完整收到路径；此处不创建真实 Unix socket。 */
    @Test public void unixSocketRequiresOptionalTransportButIsPassedToInjectedEndpoint() throws Exception {
        ExporterSettings settings = new ExporterSettings("", Collections.emptyMap(), only("tps"),
                true, "127.0.0.1", 0, "metrics.sock");
        try (ExporterRuntime runtime = new ExporterRuntime(settings)) {
            try {
                runtime.start();
                fail("TCP must not silently replace a requested Unix socket");
            } catch (UnsupportedOperationException expected) {
                assertTrue(expected.getMessage().contains("MetricsEndpoint"));
            }
        }
        FakeEndpoint endpoint = new FakeEndpoint();
        try (ExporterRuntime runtime = new ExporterRuntime(settings, endpoint)) {
            runtime.start();
            assertEquals("metrics.sock", endpoint.settings.getUnixSocketPath());
            assertEquals(20, value(endpoint.scrape.get(), "tps"), 0);
        }
    }

    /**
     * 用同一门闩同时放行抓取、业务更新和反复重启三个任务，通过 Future 传播后台异常。
     * 这是有限次数的并发回归检查，关注异常、卡死及资源收尾，不要求整份抓取具有原子一致性，
     * 也不能证明所有可能的线程交错均已覆盖。
     */
    @Test public void concurrentScrapeUpdateTickAndCloseAreSafe() throws Exception {
        Path path = temporary.newFolder().toPath();
        ExporterRuntime runtime = new ExporterRuntime(settings(false, only("entities", "playerOnline", "tickDurationMax", "worldSize")));
        ExecutorService executor = Executors.newFixedThreadPool(3);
        CountDownLatch start = new CountDownLatch(1);
        try {
            runtime.start();
            List<Future<?>> work = new ArrayList<>();
            work.add(executor.submit(() -> {
                await(start);
                for (int i = 0; i < 300; i++) { runtime.scrape(); }
            }));
            work.add(executor.submit(() -> {
                await(start);
                for (int i = 0; i < 300; i++) {
                    runtime.tick(i);
                    PlayerSnapshot player = new PlayerSnapshot(new UUID(0, i % 2), "Player");
                    runtime.playerJoined(player);
                    runtime.update(Collections.singletonList(world("world-" + (i % 2), i, path)),
                            Collections.singletonList(player));
                    runtime.playerLeft(player.getId());
                }
            }));
            work.add(executor.submit(() -> {
                await(start);
                try {
                    for (int i = 0; i < 20; i++) { runtime.close(); runtime.start(); }
                } catch (Exception failure) { throw new AssertionError(failure); }
            }));
            start.countDown();
            for (Future<?> task : work) { task.get(15, TimeUnit.SECONDS); }
        } finally {
            runtime.close();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    /**
     * 直接读取运行时依赖 JAR 的 class 文件头，确认基础类的主版本不高于 Java 8 的 52。
     * 多版本 JAR 的版本专用类及模块描述符不属于 Java 8 基础加载路径，因此跳过；
     * 该检查约束字节码版本，不替代旧 JVM 上的实际运行和 API 兼容性验证。
     */
    @Test public void micrometerAndPrometheusArtifactsHaveJavaEightBaseClasses() throws Exception {
        for (String path : System.getProperty("exporter.runtimeArtifacts").split(File.pathSeparator)) {
            File artifact = new File(path);
            assertTrue("Expected jar: " + artifact, artifact.isFile());
            try (JarFile jar = new JarFile(artifact)) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (!entry.getName().endsWith(".class") || entry.getName().startsWith("META-INF/versions/")
                            || entry.getName().equals("module-info.class")) { continue; }
                    try (DataInputStream input = new DataInputStream(jar.getInputStream(entry))) {
                        assertEquals(0xCAFEBABE, input.readInt());
                        input.readUnsignedShort();
                        assertTrue(artifact.getName() + ": " + entry.getName(), input.readUnsignedShort() <= 52);
                    }
                }
            }
        }
    }

    /** 将门闩等待的中断转成测试失败，同时保留线程中断标记，避免吞掉取消信号。 */
    private static void await(CountDownLatch latch) {
        try { latch.await(); } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /** 按端点的专用线程名检查存活线程，用于关闭后的泄漏断言。 */
    private static boolean httpThreadAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.isAlive() && thread.getName().equals("exporter-http"));
    }

    /** 建立回环请求并设置毫秒级客户端超时，避免服务端异常使测试无限等待。 */
    private static HttpURLConnection request(InetSocketAddress address, String path) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + address.getPort() + path).openConnection();
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        return connection;
    }

    /** 完整读取响应并按协议的 UTF-8 解码，兼容多次分块读取，退出时关闭流。 */
    private static String readBody(HttpURLConnection connection) throws Exception {
        try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) { output.write(buffer, 0, count); }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 不创建网络资源的端点替身，记录调用次数、配置及采集回调，并可在指定生命周期阶段抛错。
     * start 先保存回调再模拟失败，代表已经部分初始化的传输；close 故意保留回调引用，
     * 让测试验证旧 MonitoringState 自身会停止输出，而不是靠清空替身字段掩盖资源残留。
     */
    private static final class FakeEndpoint implements MetricsEndpoint {
        private int starts;
        private int closes;
        private boolean failStart;
        private boolean failClose;
        private Supplier<String> scrape;
        private ExporterSettings settings;

        @Override public void start(ExporterSettings settings, Supplier<String> scrape) throws Exception {
            starts++;
            this.settings = settings;
            this.scrape = scrape;
            if (failStart) { throw new Exception("start"); }
        }

        @Override public void close() throws Exception {
            closes++;
            if (failClose) { throw new Exception("close"); }
        }
    }
}
