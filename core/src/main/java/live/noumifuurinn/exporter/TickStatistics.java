package live.noumifuurinn.exporter;

import java.util.Arrays;

/**
 * 单个监控周期内的 tick 统计，区分“单次执行耗时”和“实际时间内的 tick 速率”。
 * 实例锁保护两个环形窗口及其游标；耗时查询只在锁内复制数组，排序在锁外进行，
 * 减少 HTTP 抓取对服务端写入线程的阻塞。重新启动运行时会创建全新的窗口。
 */
final class TickStatistics {
    // 与 Minecraft 的 100 tick 环形窗口保持一致；启动时未填满的槽位仍以 0 参与统计。
    private final long[] durations = new long[100];
    // 每 40 tick 形成一个速率样本，最多保留最近 10 个；这是按 tick 分段而非固定秒数窗口。
    private final double[] tpsSamples = new double[10];
    private int durationIndex;
    private int ticks;
    private int tpsIndex;
    private int tpsCount;
    private long lastPoll;

    /** 以单调时钟的当前纳秒值建立首个 TPS 分段的起点。 */
    TickStatistics(long now) {
        lastPoll = now;
    }

    /**
     * 写入非负纳秒耗时，并以同一单调时钟的 now 更新 TPS 分段。
     * 每 40 次调用用 40 / 实际经过秒数得到 TPS，不以耗时之和代替经过时间。
     * 非正时间差不产生样本，但仍重置分段起点；TPS 不强制截断到 20。
     */
    synchronized void tick(long duration, long now) {
        durations[durationIndex] = duration;
        durationIndex = (durationIndex + 1) % durations.length;
        if (++ticks == 40) {
            ticks = 0;
            long elapsed = now - lastPoll;
            lastPoll = now;
            if (elapsed > 0) {
                tpsSamples[tpsIndex] = 40_000_000_000.0 / elapsed;
                tpsIndex = (tpsIndex + 1) % tpsSamples.length;
                tpsCount = Math.min(tpsCount + 1, tpsSamples.length);
            }
        }
    }

    /**
     * 返回最近 100 tick 的耗时统计，单位保持纳秒，不转换为秒。
     * statistic 为 0 时取截断后的整数均值，1 取最大值，2 取上中位数，其余值取最小值。
     * 各次查询各自复制窗口，因此一次抓取中的多个统计不保证来自完全相同的窗口。
     */
    double duration(int statistic) {
        long[] copy;
        synchronized (this) {
            copy = durations.clone();
        }
        if (statistic == 0) {
            // 分别累计除以窗口长度后的商与余数，避免先求总和发生 long 溢出，
            // 同时保留原有整数纳秒均值的截断语义；返回 double 不会恢复被截断的小数。
            long quotient = 0;
            long remainder = 0;
            for (long duration : copy) {
                quotient += duration / copy.length;
                remainder += duration % copy.length;
            }
            return quotient + remainder / copy.length;
        }
        Arrays.sort(copy);
        if (statistic == 1) {
            return copy[copy.length - 1];
        }
        // 保留原有口径：偶数窗口取排序后靠上的中间项，不对中间两项求平均。
        return statistic == 2 ? copy[copy.length / 2] : copy[0];
    }

    /**
     * 返回最近至多 10 个有效分段速率的算术平均，单位为 tick/秒；无样本时默认 20。
     * 各段等权而非按时长加权；稳定 20 TPS 时完整窗口约覆盖 20 秒，卡顿时覆盖更久。
     * 不随抓取时间刷新：没有新的 tick 完成分段时，仍返回已有值。
     */
    synchronized double tps() {
        if (tpsCount == 0) {
            return 20;
        }
        double total = 0;
        for (int i = 0; i < tpsCount; i++) {
            total += tpsSamples[i];
        }
        return total / tpsCount;
    }
}
