/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.beans.factory.annotation.Value
 *  org.springframework.context.annotation.Primary
 *  org.springframework.stereotype.Component
 */
package com.halalive.agentic.web.service;

import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.api.WebSearchProvider;
import com.halalive.agentic.web.browser.PdfFetcher;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Primary
@Component
public class PageReaderRouter
implements PageReader {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(PageReaderRouter.class);
    public static final String DEFAULT_ORDER = "deepseek,playwright,browser";
    private final List<PageReader> ordered = new ArrayList<PageReader>();
    /** 单 URL 总预算（毫秒）：超过就不再尝试后续 reader（0=不限制） */
    private final long totalBudgetMs;
    /** 同一域名同一 reader 连续失败多少次后短期内跳过 */
    private final int skipAfterFails;
    /** 跳过冷却（毫秒） */
    private final long skipCooldownMs;
    /** host -> readerName -> 失败状态（记录哪些域名对哪个 provider 反复失败，降级直给后面） */
    private final Map<String, Map<String, ReaderHealth>> health = new ConcurrentHashMap<>();
    /** 域名本身解析失败的负缓存（10 分钟内同域名直接快速失败，不再启动浏览器） */
    private final Map<String, Long> dnsFailCache = new ConcurrentHashMap<>();
    private static final long DNS_FAIL_COOLDOWN_MS = 10 * 60_000L;

    static class ReaderHealth {
        int fails;
        long lastFailAt;
    }

    public PageReaderRouter(List<PageReader> all, String order) {
        this(all, order, 12000L, 2, 10 * 60_000L);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PageReaderRouter(List<PageReader> all,
                            @Value(value="${agentic.web.fetch.order:deepseek,playwright,browser}") String order,
                            @Value(value="${agentic.web.fetch.total-budget-ms:12000}") long totalBudgetMs,
                            @Value(value="${agentic.web.fetch.skip-after-fails:2}") int skipAfterFails,
                            @Value(value="${agentic.web.fetch.skip-cooldown-ms:600000}") long skipCooldownMs) {
        this.totalBudgetMs = Math.max(0L, totalBudgetMs);
        this.skipAfterFails = Math.max(1, skipAfterFails);
        this.skipCooldownMs = Math.max(1000L, skipCooldownMs);
        for (String name : order.split(",")) {
            String n = name.trim().toLowerCase();
            if (n.isEmpty()) continue;
            all.stream().filter(r -> r != this && n.equals(PageReaderRouter.nameOf(r))).findFirst().ifPresent(this.ordered::add);
        }
        for (PageReader r2 : all) {
            if (r2 == this || this.ordered.contains(r2)) continue;
            this.ordered.add(r2);
        }
        // 全局优先级：任何智能体抓取网页都优先走 DeepSeek 爬取接口（/v1/tools/fetch，URL 作为参数传入），
        // 只有它不可用/空正文/失败才轮到后面的 reader（如 browser 渲染兜底）。配置顺序不能把 deepseek 挪到后面。
        this.ordered.sort(java.util.Comparator.comparingInt(r -> "deepseek".equals(nameOf(r)) ? 0 : 1));
        log.info("[FETCH-ROUTER] candidates={} active={} totalBudgetMs={} skipAfterFails={} cooldownMs={}",
                this.ordered.stream().map(PageReaderRouter::nameOf).toList(),
                (Object)(this.active() == null ? "none" : PageReaderRouter.nameOf(this.active())),
                this.totalBudgetMs, this.skipAfterFails, this.skipCooldownMs);
    }

    private static String nameOf(PageReader reader) {
        if (reader instanceof WebSearchProvider) {
            WebSearchProvider p = (WebSearchProvider)((Object)reader);
            return p.name().toLowerCase();
        }
        String simple = reader.getClass().getSimpleName().toLowerCase();
        return simple.replace("client", "").replace("reader", "").replace("page", "");
    }

    private static String hostOf(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }

    /** 该域名对该 reader 是否处于「连续失败 → 短期跳过」状态（按域名降级，避免每个线程都撞同一个失败 provider）。 */
    private boolean isDegraded(String host, String readerName) {
        if (host == null || host.isEmpty()) return false;
        Map<String, ReaderHealth> byReader = this.health.get(host);
        if (byReader == null) return false;
        ReaderHealth h = byReader.get(readerName);
        if (h == null) return false;
        long now = System.currentTimeMillis();
        if (h.fails >= this.skipAfterFails && now - h.lastFailAt < this.skipCooldownMs) {
            return true;
        }
        if (now - h.lastFailAt >= this.skipCooldownMs) {
            byReader.remove(readerName);
            if (byReader.isEmpty()) this.health.remove(host);
        }
        return false;
    }

    private void markFail(String host, String readerName) {
        if (host == null || host.isEmpty()) return;
        Map<String, ReaderHealth> byReader = this.health.computeIfAbsent(host, k -> new ConcurrentHashMap<>());
        ReaderHealth h = byReader.computeIfAbsent(readerName, k -> new ReaderHealth());
        synchronized (h) {
            long now = System.currentTimeMillis();
            if (now - h.lastFailAt >= this.skipCooldownMs) {
                h.fails = 0;
            }
            h.fails++;
            h.lastFailAt = now;
        }
    }

    private void markOk(String host, String readerName) {
        if (host == null || host.isEmpty()) return;
        Map<String, ReaderHealth> byReader = this.health.get(host);
        if (byReader == null) return;
        byReader.remove(readerName);
        if (byReader.isEmpty()) this.health.remove(host);
    }

    private PageReader active() {
        for (PageReader r : this.ordered) {
            if (!r.ready()) continue;
            return r;
        }
        return null;
    }

    @Override
    public boolean ready() {
        return this.active() != null;
    }

    @Override
    public String missingHint() {
        PageReader r = this.ordered.isEmpty() ? null : this.ordered.get(0);
        return r == null ? "\u7f51\u9875\u6293\u53d6\u6ca1\u6709\u4efb\u4f55\u53ef\u7528\u540e\u7aef\uff1a\u81f3\u5c11\u914d\u4e00\u4e2a\uff08\u5982 deepseek.api-key\uff09" : r.missingHint();
    }

    @Override
    public Map<String, Object> read(String url) {
        long start = System.currentTimeMillis();
        // PDF 直链：浏览器打不开 PDF（ERR_ABORTED / 空正文），直接 HTTP 下载 + PDFBox 抽文本
        if (PdfFetcher.available() && PdfFetcher.looksLikePdf(url)) {
            try {
                Map<String, Object> res = PdfFetcher.fetch(url);
                String content = res == null ? null : String.valueOf(res.get("content"));
                if (content != null && !content.trim().isEmpty()) {
                    log.debug("[FETCH-ROUTER] pdf hit url={} chars={}", url, content.trim().length());
                    return res;
                }
                throw new WebSearchException(0, "PDF 正文为空（扫描件或加密）：" + url, false);
            } catch (WebSearchException e) {
                log.warn("[FETCH-ROUTER] pdf failed url={}: {}", url, e.toString());
                throw e;
            }
        }
        // 域名根本解析不了（站点下线/地址写错）时直接快速失败，别让浏览器白跑 5-9 秒刷一大段驱动日志
        String preHost = hostOf(url);
        if (!preHost.isEmpty() && !preHost.matches("^[0-9.]+$") && !preHost.contains(":")) {
            Long cachedAt = dnsFailCache.get(preHost);
            boolean recentlyFailed = cachedAt != null && System.currentTimeMillis() - cachedAt < DNS_FAIL_COOLDOWN_MS;
            if (!recentlyFailed) {
                try {
                    java.net.InetAddress.getByName(preHost);
                    dnsFailCache.remove(preHost);
                } catch (java.net.UnknownHostException uhe) {
                    dnsFailCache.put(preHost, System.currentTimeMillis());
                    log.warn("[FETCH-ROUTER] dns fail host={} url={}", preHost, url);
                    throw new WebSearchException(0, "域名无法解析（" + preHost + "），站点可能已下线或地址写错；该页面抓不了，换一个来源", false);
                }
            } else {
                log.debug("[FETCH-ROUTER] dns fail cached host={} url={}", preHost, url);
                throw new WebSearchException(0, "域名无法解析（" + preHost + "），站点可能已下线或地址写错；该页面抓不了，换一个来源", false);
            }
        }
        WebSearchException last = null;
        Map<String, Object> lastResult = null;
        String host = hostOf(url);
        List<String> tried = new ArrayList<>();
        for (PageReader r : this.ordered) {
            if (!r.ready()) continue;
            String name = nameOf(r);
            if (isDegraded(host, name)) {
                log.debug("[FETCH-ROUTER] skip {} for {}（近期连续失败，冷却中）", name, host);
                continue;
            }
            if (this.totalBudgetMs > 0 && System.currentTimeMillis() - start >= this.totalBudgetMs) {
                log.warn("[FETCH-ROUTER] budget exhausted {}ms url={} tried={}", this.totalBudgetMs, url, tried);
                break;
            }
            tried.add(name);
            try {
                Map<String, Object> res = r.read(url);
                String content = res == null ? null : String.valueOf(res.get("content"));
                if (content != null && !content.trim().isEmpty()) {
                    markOk(host, name);
                    log.debug("[FETCH-ROUTER] {} hit url={} chars={}", name, url, content.trim().length());
                    return res;
                }
                // 空正文（反爬/JS 渲染页常见）：记下结果，继续试下一个 reader（浏览器兜底）
                markFail(host, name);
                lastResult = res;
                log.warn("[FETCH-ROUTER] {} empty content url={}, falling through", name, url);
                // 浏览器 reader 都拿不到正文时，再继续打下一个 provider 只是空耗预算：明确终止该 URL 的回退
                if ("playwright".equals(name) || "browser".equals(name)) {
                    log.warn("[FETCH-ROUTER] {} empty content url={}, stop fallback (browser tried)", name, url);
                    break;
                }
            } catch (WebSearchException e) {
                last = e;
                markFail(host, name);
                log.warn("[FETCH-ROUTER] {} failed url={}: {}", name, url, e.toString());
            }
        }
        if (lastResult != null) return lastResult;
        if (last != null) throw last;
        throw new WebSearchException(0, this.missingHint(), false);
    }
}
