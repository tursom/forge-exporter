package live.noumifuurinn.exporter;

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** 通过公开构造器和读取接口验证端口复用配置，不启动传输或游戏服务端。 */
public class ExporterSettingsTest {
    @Test public void 复用与非空套接字路径互斥且禁用时仍拒绝() {
        for (boolean 启用 : new boolean[] {false, true}) {
            for (String 路径 : new String[] {"/tmp/指标.sock", " "}) {
                IllegalArgumentException 异常 = assertThrows(IllegalArgumentException.class,
                        () -> new ExporterSettings("mc.", Collections.emptyMap(), Collections.emptyMap(),
                                启用, "0.0.0.0", 9225, 路径, true));
                assertTrue(异常.getMessage().contains("reuseMinecraftPort"));
                assertTrue(异常.getMessage().contains("unixSocketPath"));
                assertTrue(异常.getMessage().contains("互斥"));
            }
        }
    }

    @Test public void 关闭复用时新旧构造器均保留套接字路径() {
        for (boolean 启用 : new boolean[] {false, true}) {
            ExporterSettings 旧配置 = new ExporterSettings("mc.", Collections.emptyMap(), Collections.emptyMap(),
                    启用, "localhost", 9225, "/tmp/指标.sock");
            ExporterSettings 配置 = new ExporterSettings("mc.", Collections.emptyMap(), Collections.emptyMap(),
                    启用, "localhost", 9225, "/tmp/指标.sock", false);
            for (ExporterSettings 当前 : new ExporterSettings[] {旧配置, 配置}) {
                assertFalse(当前.isReuseMinecraftPort());
                assertEquals(启用, 当前.isPrometheusEnabled());
                assertEquals("/tmp/指标.sock", 当前.getUnixSocketPath());
            }
        }
    }

    @Test public void 复用开关不改变空引用和映射空键值校验() {
        for (boolean 复用 : new boolean[] {false, true}) {
            assertThrows(NullPointerException.class, () -> new ExporterSettings(null,
                    Collections.emptyMap(), Collections.emptyMap(), false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", null,
                    Collections.emptyMap(), false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", Collections.emptyMap(),
                    null, false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", Collections.emptyMap(),
                    Collections.emptyMap(), false, null, 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", Collections.emptyMap(),
                    Collections.emptyMap(), false, "localhost", 9225, null, 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("",
                    Collections.singletonMap(null, "标签"), Collections.emptyMap(), false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("",
                    Collections.singletonMap("标签", null), Collections.emptyMap(), false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", Collections.emptyMap(),
                    Collections.singletonMap(null, true), false, "localhost", 9225, "", 复用));
            assertThrows(NullPointerException.class, () -> new ExporterSettings("", Collections.emptyMap(),
                    Collections.singletonMap("tps", null), false, "localhost", 9225, "", 复用));
        }
    }

    @Test public void 复用和禁用均不绕过端口范围校验且边界值保留() {
        for (boolean 复用 : new boolean[] {false, true}) {
            for (boolean 启用 : new boolean[] {false, true}) {
                for (int 端口 : new int[] {-1, 65536}) {
                    assertThrows(IllegalArgumentException.class, () -> new ExporterSettings("",
                            Collections.emptyMap(), Collections.emptyMap(), 启用, "localhost", 端口, "", 复用));
                }
                for (int 端口 : new int[] {0, 65535}) {
                    ExporterSettings 配置 = new ExporterSettings("", Collections.emptyMap(), Collections.emptyMap(),
                            启用, "", 端口, "", 复用);
                    assertEquals(端口, 配置.getPort());
                    assertEquals("", 配置.getHost());
                    assertEquals("", 配置.getPrefix());
                    assertEquals(启用, 配置.isPrometheusEnabled());
                    assertEquals(复用, 配置.isReuseMinecraftPort());
                }
            }
        }
        for (int 端口 : new int[] {-1, 65536}) {
            assertThrows(IllegalArgumentException.class, () -> new ExporterSettings("",
                    Collections.emptyMap(), Collections.emptyMap(), false, "localhost", 端口, ""));
        }
        assertThrows(NullPointerException.class, () -> new ExporterSettings("",
                Collections.emptyMap(), Collections.emptyMap(), false, "localhost", 9225, null));
    }

    @Test public void 复用配置继续防御性复制映射并保留默认指标开关() {
        Map<String, String> 标签 = new LinkedHashMap<>();
        标签.put("区域", "测试");
        Map<String, Boolean> 指标 = new LinkedHashMap<>();
        指标.put("tps", false);
        ExporterSettings 配置 = new ExporterSettings("自定义.", 标签, 指标, true, "localhost", 9225, "", true);
        标签.clear();
        指标.clear();
        assertEquals("自定义.", 配置.getPrefix());
        assertEquals(Collections.singletonMap("区域", "测试"), 配置.getTags());
        assertEquals(Collections.singletonMap("tps", false), 配置.getMeters());
        assertFalse(配置.isMeterEnabled("tps"));
        assertTrue(配置.isMeterEnabled("未配置"));
        assertThrows(UnsupportedOperationException.class, () -> 配置.getTags().put("新增", "标签"));
        assertThrows(UnsupportedOperationException.class, () -> 配置.getMeters().put("新增", true));
    }

    @Test public void 旧构造器默认关闭复用且新构造器保留显式开关() {
        ExporterSettings 旧配置 = new ExporterSettings("mc.", Collections.emptyMap(), Collections.emptyMap(),
                true, "0.0.0.0", 9225, "");
        assertFalse(旧配置.isReuseMinecraftPort());
        for (boolean 复用 : new boolean[] {false, true}) {
            ExporterSettings 配置 = new ExporterSettings("mc.", Collections.emptyMap(), Collections.emptyMap(),
                    true, "0.0.0.0", 9225, "", 复用);
            assertEquals(复用, 配置.isReuseMinecraftPort());
            assertEquals("0.0.0.0", 配置.getHost());
            assertEquals(9225, 配置.getPort());
            assertEquals("", 配置.getUnixSocketPath());
        }
    }
}
