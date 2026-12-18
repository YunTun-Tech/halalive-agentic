/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.stereotype.Component
 */
package com.halalive.agentic.web.service;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.QualityTier;
import com.halalive.agentic.web.api.ResearchQuery;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.WebSearchRouter;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class WebResearchService {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(WebResearchService.class);
    public static final int PAGE_CONTENT_MAX = 5000;
    public static final int TOTAL_CONTENT_MAX = 18000;
    public static final int INLINE_MIN_CHARS = 300;
    public static final int MAX_READ_PER_CALL = 5;
    private final WebSearchRouter router;
    private final PageReader pageReader;
    private static final String[] NOISE_HOSTS = new String[]{"alibaba.com", "1688.com", "made-in-china.com", "aliexpress.com", "globalsources.com", "indiamart.com", "ec21.com", "tradewheel.com", "dhgate.com", "51sole.com", "hc360.com", "marketresearch.com", "marketpublishers.com", "qyresearch", "researchandmarkets.com", "grandviewresearch.com", "statista.com", "mordorintelligence.com"};

    public Outcome search(ResearchQuery q) {
        int wanted = WebResearchService.clamp(q.getCount(), 1, 50);
        List<Map<String, Object>> raw = this.router.search(q.getQuery(), WebResearchService.fetchCount(wanted), q.isNeedContent(), q.getOriQuestion());
        return this.rank(raw, wanted);
    }

    public Outcome searchAndRead(ResearchQuery q) {
        ResearchQuery withContent = new ResearchQuery(q.getQuery()).setCount(q.getCount()).setReadTop(q.getReadTop()).setOriQuestion(q.getOriQuestion()).setLocalization(q.getLocalization()).setNeedContent(true);
        Outcome out = this.search(withContent);
        out.readStats = this.read(out.rows, WebResearchService.clamp(q.getReadTop(), 0, 5));
        return out;
    }

    private Outcome rank(List<Map<String, Object>> raw, int wanted) {
        Outcome out = new Outcome(wanted);
        ArrayList<Map<String, Object>> kept = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : raw) {
            Integer authority;
            String url = WebResearchService.str(r.get("url"));
            if (WebResearchService.isNoiseResult(url == null ? "" : url)) {
                ++out.droppedNoise;
                continue;
            }
            Double rerank = WebResearchService.dblOrNull(r.get("rerankScore"));
            QualityTier tier = QualityTier.of(rerank, authority = WebResearchService.intOrNull(r.get("authority")));
            if (tier.dropped()) {
                ++out.droppedLow;
                continue;
            }
            LinkedHashMap<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("title", r.get("title"));
            row.put("url", url);
            row.put("domain", WebResearchService.domain(url));
            row.put("sourceType", WebResearchService.guessSourceType(url));
            row.put("quality", tier.name());
            row.put("rerankScore", rerank);
            row.put("authority", authority);
            row.put("date", r.get("date"));
            row.put("summary", WebResearchService.trim(WebResearchService.str(r.get("summary")), 900));
            if (r.get("content") != null) {
                row.put("_inline", WebResearchService.str(r.get("content")));
            }
            kept.add(row);
        }
        kept.sort((a, b) -> {
            int byTier = Integer.compare(QualityTier.parse(WebResearchService.str(b.get("quality"))).rank(), QualityTier.parse(WebResearchService.str(a.get("quality"))).rank());
            if (byTier != 0) {
                return byTier;
            }
            int byRerank = Double.compare(WebResearchService.num(b.get("rerankScore")), WebResearchService.num(a.get("rerankScore")));
            if (byRerank != 0) {
                return byRerank;
            }
            return Double.compare(WebResearchService.num(b.get("authority")), WebResearchService.num(a.get("authority")));
        });
        out.fetchedCount = kept.size();
        if (kept.size() > wanted) {
            kept = new ArrayList(kept.subList(0, wanted));
        }
        out.rows = kept;
        return out;
    }

    private ReadStats read(List<Map<String, Object>> rows, int readTop) {
        ReadStats stats = new ReadStats(readTop);
        if (readTop <= 0) {
            for (Map<String, Object> row : rows) {
                row.remove("_inline");
                row.put("read", WebResearchService.skipped("\u672a\u8981\u6c42\u8bfb\u53d6"));
            }
            return stats;
        }
        LinkedHashSet<String> seenDomain = new LinkedHashSet<String>();
        int budget = readTop;
        // 单次 web_search_read 的读正文阶段总预算，避免多页累加超过引擎工具超时（60s）导致整次调用失败
        long readDeadline = System.currentTimeMillis() + readBudgetMs();
        for (Map<String, Object> row : rows) {
            String inlineText = WebResearchService.str(row.remove("_inline"));
            row.put("read", WebResearchService.skipped("\u672a\u8981\u6c42\u8bfb\u53d6"));
            if (budget <= 0) {
                ++stats.skipped;
                continue;
            }
            String url = WebResearchService.str(row.get("url"));
            String dom = WebResearchService.str(row.get("domain"));
            String srcType = WebResearchService.str(row.get("sourceType"));
            if (dom == null || dom.isEmpty() || !seenDomain.add(dom)) {
                ++stats.skipped;
                continue;
            }
            if ("SOCIAL".equals(srcType) || "DIRECTORY".equals(srcType)) {
                row.put("read", WebResearchService.skipped("\u793e\u5a92/\u540d\u5f55\u9875\u6293\u4e0d\u5230\u6b63\u6587\uff0c\u53ea\u6309\u6458\u8981\u5f53\u7ebf\u7d22"));
                ++stats.skipped;
                continue;
            }
            if (stats.contentChars >= 18000) {
                ++stats.skipped;
                continue;
            }
            if (System.currentTimeMillis() > readDeadline) {
                row.put("read", WebResearchService.skipped("读取时间预算用尽，改用摘要"));
                ++stats.skipped;
                continue;
            }
            --budget;
            boolean inlineFallback = inlineText != null && inlineText.length() >= 300;
            if (!WebResearchService.safeUrl(url)) {
                if (inlineFallback) {
                    WebResearchService.emitInline(row, inlineText, stats);
                    continue;
                }
                row.put("read", WebResearchService.skipped("\u975e\u516c\u5f00 http(s) \u5730\u5740\uff0c\u62d2\u7edd\u6293\u53d6"));
                ++stats.skipped;
                continue;
            }
            if (this.pageReader == null || !this.pageReader.ready()) {
                if (inlineFallback) {
                    WebResearchService.emitInline(row, inlineText, stats);
                    continue;
                }
                row.put("read", WebResearchService.skipped("\u6293\u53d6\u672a\u914d\u7f6e\uff08\u7f3a deepseek.api-key\uff09\uff0c\u53ea\u80fd\u7528\u6458\u8981"));
                ++stats.skipped;
                continue;
            }
            // 读正文优先走 PageReader（DeepSeek 爬取接口 /v1/tools/fetch，待爬取 URL 作为参数传入），
            // 搜索接口自带的 need_content 正文只在抓取不可用/空正文/失败时兜底。
            try {
                String body;
                Map<String, Object> page = this.pageReader.read(url);
                String string = body = page == null || page.get("content") == null ? "" : String.valueOf(page.get("content"));
                if (body.isBlank()) {
                    if (inlineFallback) {
                        WebResearchService.emitInline(row, inlineText, stats);
                        continue;
                    }
                    row.put("read", WebResearchService.status("EMPTY", 0, "\u9875\u9762\u65e0\u53ef\u63d0\u53d6\u6b63\u6587\uff08\u62e6\u622a\u6216\u9700\u767b\u5f55\uff09\uff0c\u4e0d\u8981\u636e\u6b64\u63a8\u65ad\u300c\u6ca1\u6709\u8fd9\u4e2a\u4fe1\u606f\u300d"));
                    ++stats.empty;
                    continue;
                }
                String kept = WebResearchService.trim(body, Math.min(5000, 18000 - stats.contentChars));
                stats.contentChars = stats.contentChars + (kept == null ? 0 : kept.length());
                LinkedHashMap<String, Object> r = new LinkedHashMap<String, Object>();
                r.put("status", "FETCHED");
                r.put("chars", body.length());
                r.put("content", kept);
                if (body.length() > (kept == null ? 0 : kept.length())) {
                    r.put("truncated", true);
                }
                row.put("read", r);
                ++stats.fetched;
            }
            catch (WebSearchException e) {
                if (inlineFallback) {
                    WebResearchService.emitInline(row, inlineText, stats);
                    continue;
                }
                int code = e.getStatus();
                if (code == 403 || code == 404) {
                    ++stats.blocked;
                    row.put("read", WebResearchService.status("BLOCKED", code, code == 403 ? "\u7ad9\u70b9\u62d2\u7edd\u6293\u53d6\uff08\u5b89\u5168\u7b56\u7565\uff09" : "\u9875\u9762\u4e0d\u53ef\u7528/\u65e0\u6b63\u6587"));
                    continue;
                }
                ++stats.empty;
                row.put("read", WebResearchService.status("ERROR", code, "\u6293\u53d6\u5931\u8d25\uff1a" + e.getMessage()));
            }
            catch (Exception e) {
                if (inlineFallback) {
                    WebResearchService.emitInline(row, inlineText, stats);
                    continue;
                }
                ++stats.empty;
                row.put("read", WebResearchService.status("ERROR", 0, String.valueOf(e.getMessage())));
            }
        }
        return stats;
    }

    private static void emitInline(Map<String, Object> row, String inlineText, ReadStats stats) {
        String body = WebResearchService.trim(inlineText, Math.min(5000, 18000 - stats.contentChars));
        stats.contentChars = stats.contentChars + (body == null ? 0 : body.length());
        ++stats.inline;
        LinkedHashMap<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("status", "INLINE");
        r.put("chars", body == null ? 0 : body.length());
        r.put("content", body);
        row.put("read", r);
    }

    private static long readBudgetMs() {
        String v = System.getProperty("agentic.web.search.read-budget-ms", System.getenv("AGENTIC_WEB_SEARCH_READ_BUDGET_MS"));
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(3000L, Long.parseLong(v.trim()));
            } catch (Exception ignored) {
            }
        }
        return 25000L;
    }

    public static int fetchCount(int wanted) {
        int n = WebResearchService.clamp(wanted, 1, 50);
        return Math.min(50, n * 2 + 2);
    }

    public static Map<String, Object> qualityCounts(List<Map<String, Object>> rows) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        for (QualityTier t : new QualityTier[]{QualityTier.HIGH, QualityTier.NORMAL, QualityTier.LOW, QualityTier.UNKNOWN}) {
            m.put(t.name(), 0);
        }
        for (Map map : rows) {
            String k = WebResearchService.str(map.get("quality"));
            if (k == null || !m.containsKey(k)) continue;
            m.put(k, ((Number)m.get(k)).intValue() + 1);
        }
        return m;
    }

    public static boolean isNoiseResult(String url) {
        if (url == null || url.isBlank()) {
            return true;
        }
        String u = url.toLowerCase(Locale.ROOT);
        for (String host : NOISE_HOSTS) {
            if (!u.contains(host)) continue;
            return true;
        }
        return false;
    }

    public static String guessSourceType(String url) {
        String h = WebResearchService.domain(url);
        if (h == null || h.isEmpty()) {
            return "OTHER";
        }
        if (h.endsWith(".gov") || h.endsWith(".gov.sa") || h.endsWith(".gov.pl") || h.contains("chamber") || h.contains("europa.eu")) {
            return "GOV";
        }
        if (h.contains("compabase") || h.contains("krs") || h.contains("registr") || h.contains("dnb.com") || h.contains("creditsafe") || h.contains("marketscreener")) {
            return "REGISTRY";
        }
        if (h.contains("alibaba") || h.contains("europages") || h.contains("kompass") || h.contains("trade.gov") || h.contains("yellowpages") || h.contains("b2b") || h.contains("exportersindia")) {
            return "DIRECTORY";
        }
        if (h.contains("linkedin") || h.contains("facebook") || h.contains("instagram") || h.contains("twitter") || h.contains("x.com") || h.contains("youtube") || h.contains("tiktok") || h.contains("telegram")) {
            return "SOCIAL";
        }
        if (h.contains("news") || h.contains("reuters") || h.contains("bloomberg") || h.contains("gazeta") || h.contains("rp.pl") || h.contains("parkiet")) {
            return "NEWS";
        }
        return "OFFICIAL";
    }

    public static boolean safeUrl(String url) {
        String host;
        if (url == null || url.length() > 8192) {
            return false;
        }
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            return false;
        }
        try {
            host = URI.create(url.trim()).getHost();
        }
        catch (Exception e) {
            return false;
        }
        if (host == null || host.isBlank()) {
            return false;
        }
        return !(host = host.toLowerCase(Locale.ROOT)).equals("localhost") && !host.equals("0.0.0.0") && !host.endsWith(".local") && !host.startsWith("127.") && !host.startsWith("10.") && !host.startsWith("192.168.") && !host.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*") && !host.startsWith("169.254.") && !host.contains(":") && !host.matches("^\\d+(\\.\\d+){3}$");
    }

    public static String domain(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            String h = URI.create(url.trim()).getHost();
            if (h == null) {
                return "";
            }
            return h.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
        }
        catch (Exception e) {
            return "";
        }
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static Map<String, Object> skipped(String reason) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("status", "SKIPPED");
        m.put("chars", 0);
        m.put("reason", reason);
        return m;
    }

    private static Map<String, Object> status(String status, int httpStatus, String reason) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("status", status);
        m.put("chars", 0);
        if (httpStatus > 0) {
            m.put("httpStatus", httpStatus);
        }
        m.put("reason", reason);
        return m;
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static Double dblOrNull(Object v) {
        if (v instanceof Number) {
            Number n = (Number)v;
            return n.doubleValue();
        }
        try {
            return v == null ? null : Double.valueOf(String.valueOf(v).trim());
        }
        catch (Exception e) {
            return null;
        }
    }

    private static Integer intOrNull(Object v) {
        if (v instanceof Number) {
            Number n = (Number)v;
            return n.intValue();
        }
        try {
            return v == null ? null : Integer.valueOf(String.valueOf(v).trim());
        }
        catch (Exception e) {
            return null;
        }
    }

    private static double num(Object v) {
        if (v instanceof Number) {
            Number n = (Number)v;
            return Math.max(0.0, n.doubleValue());
        }
        return 0.0;
    }

    public static String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        int limit = Math.max(200, max);
        return s.length() <= limit ? s : s.substring(0, limit) + "\u2026";
    }

    @Generated
    public WebResearchService(WebSearchRouter router, PageReader pageReader) {
        this.router = router;
        this.pageReader = pageReader;
    }

    public static class Outcome {
        public List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        public final int requested;
        public int fetchedCount;
        public int droppedNoise;
        public int droppedLow;
        public ReadStats readStats;

        Outcome(int requested) {
            this.requested = requested;
        }
    }

    public static class ReadStats {
        public final int requested;
        public int inline;
        public int fetched;
        public int blocked;
        public int empty;
        public int skipped;
        public int contentChars;

        ReadStats(int requested) {
            this.requested = requested;
        }

        public Map<String, Object> toMap() {
            LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("requested", this.requested);
            m.put("inline", this.inline);
            m.put("fetched", this.fetched);
            m.put("blocked", this.blocked);
            m.put("empty", this.empty);
            m.put("skipped", this.skipped);
            m.put("contentChars", this.contentChars);
            return m;
        }
    }
}

