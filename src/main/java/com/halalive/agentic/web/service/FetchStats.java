package com.halalive.agentic.web.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 三种「读网页正文」路径的进程内累计统计（内存聚合，重启清零）。
 *
 * <p>三条路径各自独立计数，用于量化对比「哪个路径更容易成功、更快」：</p>
 * <ul>
 *   <li>{@link #DEEPSEEK_FETCH}     —— DeepSeekSearchClient.fetch（/v1/tools/fetch，自拼的便宜路径）</li>
 *   <li>{@link #BROWSER}            —— BrowserPageReader（headless Chrome 兜底）</li>
 *   <li>{@link #DEEPSEEK_READ_URL}  —— DeepSeekResearchTool 内部的服务端 read_url（deepseek_read_url 工具）</li>
 * </ul>
 *
 * <p>每次 record 累计；某路径每累计 {@link #LOG_EVERY} 次打一条 info 汇总（进 info.log）。
 * 需要按需查询时调 {@link #snapshot()}。</p>
 */
public final class FetchStats {

    public static final String DEEPSEEK_FETCH = "deepseek_fetch";
    public static final String BROWSER = "browser";
    public static final String DEEPSEEK_READ_URL = "deepseek_read_url";
    public static final String PLAYWRIGHT = "playwright";

    private static final Logger log = LoggerFactory.getLogger(FetchStats.class);
    private static final int LOG_EVERY = 20;

    private static final ConcurrentHashMap<String, Counter> COUNTERS = new ConcurrentHashMap<>();

    private FetchStats() {
    }

    /**
     * 记录一次读页结果。
     *
     * @param path      路径标识（三个常量之一）
     * @param ok        是否成功拿到正文
     * @param empty     是否「拿到响应但正文为空」（反爬/JS 渲染/需登录）
     * @param elapsedMs 耗时
     */
    public static void record(String path, boolean ok, boolean empty, long elapsedMs) {
        Counter c = COUNTERS.computeIfAbsent(path, k -> new Counter(k));
        long n = c.record(ok, empty, elapsedMs);
        if (n % LOG_EVERY == 0) {
            log.info("[FETCH-STATS] {} {}", c.name, c.snapshot());
        }
    }

    /** 三条路径的累计快照，按固定顺序输出，便于横向对比。 */
    public static Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String p : new String[]{DEEPSEEK_FETCH, BROWSER, PLAYWRIGHT, DEEPSEEK_READ_URL}) {
            Counter c = COUNTERS.get(p);
            out.put(p, c == null ? Counter.empty(p) : c.snapshot());
        }
        return out;
    }

    private static final class Counter {
        final String name;
        final LongAdder attempts = new LongAdder();
        final LongAdder success = new LongAdder();
        final LongAdder empty = new LongAdder();
        final LongAdder failure = new LongAdder();
        final LongAdder totalMs = new LongAdder();

        Counter(String name) {
            this.name = name;
        }

        long record(boolean ok, boolean emptyResult, long elapsedMs) {
            attempts.increment();
            totalMs.add(Math.max(0L, elapsedMs));
            if (ok) {
                success.increment();
            } else if (emptyResult) {
                empty.increment();
            } else {
                failure.increment();
            }
            return attempts.sum();
        }

        Map<String, Object> snapshot() {
            long a = attempts.sum();
            long s = success.sum();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attempts", a);
            m.put("success", s);
            m.put("empty", empty.sum());
            m.put("failure", failure.sum());
            m.put("successRatePct", a == 0 ? 0.0 : Math.round(s * 1000.0 / a) / 10.0);
            m.put("avgMs", a == 0 ? 0 : totalMs.sum() / a);
            return m;
        }

        static Map<String, Object> empty(String name) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attempts", 0);
            m.put("success", 0);
            m.put("empty", 0);
            m.put("failure", 0);
            m.put("successRatePct", 0.0);
            m.put("avgMs", 0);
            return m;
        }
    }
}
