package com.halalive.agentic.web.tool;

import com.halalive.agentic.capability.AgenticTool;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.WebSearchException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@AgenticTool(name = "web_fetch", description = "Fetch one web page as Markdown (title + content) for close reading", displayName = "网页抓取", displayDescription = "抓取单个网页正文（Markdown），用于核对公司信息与产品线；已知 URL 抓取优先走 DeepSeek 抓取接口（URL 作为参数）", tags = {"web", "research"})
public class WebFetchTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(WebFetchTool.class);
    private static final int CONTENT_MAX = 8000;
    private static final int MAX_PAGES_PER_HOST = intProp("agentic.web.fetch.max-pages-per-host", "AGENTIC_WEB_FETCH_MAX_PAGES_PER_HOST", 8);
    private static final long CACHE_TTL_MS = 600000L;
    private static final Map<String, Map<String, Object>> PAGE_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> URL_FETCHED_AT = new ConcurrentHashMap<>();
    private static final Map<String, Integer> HOST_HITS = new ConcurrentHashMap<>();
    private static final Map<String, Long> HOST_WINDOW_START = new ConcurrentHashMap<>();
    private static final Map<String, Long> FAILED_URLS = new ConcurrentHashMap<>();
    private final PageReader reader;

    public WebFetchTool(PageReader reader) {
        this.reader = reader;
    }

    @Override
    public ToolDefinition getDefinition() {
        return ToolDefinition.builder()
                .name("web_fetch")
                .description("PREFERRED way to read any specific web page: pass the URL as the url parameter; the backend routes to DeepSeek fetch API (/v1/tools/fetch with url param) first, browser only fallback. Returns {title, content} as Markdown. Use it after web_search when a specific page matters (their about page, product list, a news item). Only http/https URLs with a host. Content may be empty if the site blocks crawling — then say so instead of guessing.")
                .parameters(List.of(ToolDefinition.ParameterDef.builder().name("url").type("string").description("Absolute http(s) URL").required(true).build()))
                .tags(Set.of("web", "research"))
                .requiresApproval(false)
                .build();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        return WebToolExecutors.supply(() -> {
            Object raw = input.getArguments().get("url");
            String url = raw == null ? "" : String.valueOf(raw).trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return fail(input, "url must be absolute http(s)");
            }
            String host = hostOf(url);
            if (isPrivateHost(host)) {
                return fail(input, "拒绝抓取内网/保留地址：" + url);
            }
            long now = System.currentTimeMillis();
            Map<String, Object> cached = PAGE_CACHE.get(url);
            Long cachedAt = URL_FETCHED_AT.get(url);
            if (cached != null && cachedAt != null && now - cachedAt < CACHE_TTL_MS) {
                LinkedHashMap<String, Object> out = new LinkedHashMap<>(cached);
                out.put("cached", true);
                return ok(input, out);
            }
            int hits;
            synchronized (HOST_HITS) {
                Long winStart = HOST_WINDOW_START.get(host);
                if (winStart == null || now - winStart >= CACHE_TTL_MS) {
                    HOST_WINDOW_START.put(host, now);
                    HOST_HITS.put(host, 0);
                }
                hits = HOST_HITS.merge(host, 1, Integer::sum);
            }
            if (hits > MAX_PAGES_PER_HOST) {
                return fail(input, "该域名 10 分钟内已抓 " + MAX_PAGES_PER_HOST + " 个页面（" + host + "），先用手上已抓到的内容判断；资料够就直接保存，不够再换别的来源。");
            }
            if (isAntiScrape(host)) {
                return fail(input, "反爬站点，抓不到正文（" + host + "）。改用搜索结果摘要或换来源。");
            }
            if (reader == null || !reader.ready()) {
                return fail(input, "TOOL_UNAVAILABLE: 网页抓取未配置" + (reader == null ? "" : "（" + reader.missingHint() + "）") + "。不要重试，告诉用户去配置。");
            }
            try {
                return fetchOk(input, url, now);
            } catch (WebSearchException e) {
                // 子路径 404（常见于 /contact、/contact-us 等联系方式页）→ 降级抓首页，避免反复 404 浪费 token
                String fallback = normalizeToHome(url);
                if (e.getStatus() == 404 && fallback != null && !fallback.equals(url)) {
                    Long failedAt = FAILED_URLS.get(url);
                    if (failedAt == null || now - failedAt >= CACHE_TTL_MS) {
                        FAILED_URLS.put(url, now);
                        try {
                            Map<String, Object> page = reader.read(fallback);
                            String fbContent = page == null || page.get("content") == null ? "" : String.valueOf(page.get("content"));
                            if (!fbContent.isBlank()) {
                                LinkedHashMap<String, Object> out = new LinkedHashMap<>();
                                out.put("url", fallback);
                                out.put("title", page == null ? null : page.get("title"));
                                out.put("content", fbContent.length() <= CONTENT_MAX ? fbContent : fbContent.substring(0, CONTENT_MAX) + "…");
                                out.put("truncated", fbContent.length() > CONTENT_MAX);
                                out.put("note", "原链接 " + url + " 返回 404，已降级抓取首页。");
                                PAGE_CACHE.put(fallback, new LinkedHashMap<>(out));
                                URL_FETCHED_AT.put(fallback, System.currentTimeMillis());
                                return ok(input, out);
                            }
                        } catch (Exception ignored) {
                            FAILED_URLS.put(fallback, now);
                        }
                    }
                }
                return fail(input, "抓取失败 HTTP " + e.getStatus() + "：" + e.getMessage() + (e.isRetryable() ? "（可稍后重试一次）" : "（该页面抓不了，换一个来源）"));
            } catch (Exception e) {
                log.warn("[TOOL-WEB-FETCH] failed: {}", e.toString());
                return fail(input, "抓取失败：" + e.getMessage());
            }
        });
    }

    private ToolResult fetchOk(ToolInput input, String url, long now) {
        Map<String, Object> page = reader.read(url);
        String content = page == null || page.get("content") == null ? "" : String.valueOf(page.get("content"));
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("url", url);
        out.put("title", page == null ? null : page.get("title"));
        out.put("content", content.length() <= CONTENT_MAX ? content : content.substring(0, CONTENT_MAX) + "…");
        out.put("truncated", content.length() > CONTENT_MAX);
        if (content.isBlank()) {
            out.put("note", "页面没有可提取正文（可能被站点拦截或需要登录）。不要据此推断「页面里没有这个信息」。");
        }
        PAGE_CACHE.put(url, new LinkedHashMap<>(out));
        URL_FETCHED_AT.put(url, System.currentTimeMillis());
        log.debug("[TOOL-WEB-FETCH] url={} chars={}", url, content.length());
        return ok(input, out);
    }

    private static ToolResult ok(ToolInput input, Map<String, Object> data) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(true).data(data).build();
    }

    private static ToolResult fail(ToolInput input, String message) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(false).errorMessage(message).build();
    }

    private static int intProp(String prop, String env, int def) {
        String v = System.getProperty(prop, System.getenv(env));
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(1, Math.min(100, Integer.parseInt(v.trim())));
            } catch (Exception ignored) {
            }
        }
        return def;
    }

    private static String hostOf(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }

    private static String normalizeToHome(String url) {
        try {
            URI u = URI.create(url);
            String path = u.getPath();
            if (path == null || path.isEmpty() || "/".equals(path)) {
                return null;
            }
            return u.getScheme() + "://" + u.getHost() + "/";
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isPrivateHost(String host) {
        if (host == null || host.isBlank()) return true;
        return host.equals("localhost") || host.equals("0.0.0.0") || host.endsWith(".local") || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*") || host.startsWith("169.254.");
    }

    static boolean isAntiScrape(String host) {
        return host.contains("linkedin.") || host.contains("facebook.") || host.contains("instagram.") || host.equals("x.com") || host.contains("twitter.") || host.contains("tiktok.");
    }
}
