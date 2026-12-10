/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.stereotype.Component
 */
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
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@AgenticTool(name="web_fetch", description="Fetch one web page as Markdown (title + content) for close reading", displayName="\u7f51\u9875\u6293\u53d6", displayDescription="\u6293\u53d6\u5355\u4e2a\u7f51\u9875\u6b63\u6587\uff08Markdown\uff09\uff0c\u7528\u4e8e\u6838\u5bf9\u516c\u53f8\u4fe1\u606f\u4e0e\u4ea7\u54c1\u7ebf", tags={"web", "research"})
public class WebFetchTool
implements Tool {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(WebFetchTool.class);
    private static final String LOG_TAG = "[TOOL-WEB-FETCH]";
    private static final int CONTENT_MAX = 8000;
    private static final int MAX_PAGES_PER_HOST = 3;
    private static final long HOST_COOLDOWN_MS = 600000L;
    private static final Map<String, Map<String, Object>> PAGE_CACHE = new ConcurrentHashMap<String, Map<String, Object>>();
    private static final Map<String, Long> URL_FETCHED_AT = new ConcurrentHashMap<String, Long>();
    private static final Map<String, Integer> HOST_HITS = new ConcurrentHashMap<String, Integer>();
    private final PageReader reader;

    @Override
    public ToolDefinition getDefinition() {
        return ToolDefinition.builder().name("web_fetch").description("Fetch ONE page and return {title, content} as Markdown. Use it after web_search when a specific page matters (their about page, product list, a news item). Only http/https URLs with a host. Content may be empty if the site blocks crawling \u2014 then say so instead of guessing.").parameters(List.of(ToolDefinition.ParameterDef.builder().name("url").type("string").description("Absolute http(s) URL").required(true).build())).tags(Set.of("web", "research")).requiresApproval(false).build();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        return CompletableFuture.supplyAsync(() -> {
            String url;
            Object raw = input.getArguments().get("url");
            String string = url = raw == null ? "" : String.valueOf(raw).trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return WebFetchTool.fail(input, "url must be absolute http(s)");
            }
            String host = WebFetchTool.hostOf(url);
            if (WebFetchTool.isPrivateHost(host)) {
                return WebFetchTool.fail(input, "\u62d2\u7edd\u6293\u53d6\u5185\u7f51/\u4fdd\u7559\u5730\u5740\uff1a" + url);
            }
            long now = System.currentTimeMillis();
            Map<String, Object> cached = PAGE_CACHE.get(url);
            Long cachedAt = URL_FETCHED_AT.get(url);
            if (cached != null && cachedAt != null && now - cachedAt < 600000L) {
                LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>(cached);
                out.put("cached", true);
                return WebFetchTool.ok(input, out);
            }
            int hits = HOST_HITS.merge(host, 1, Integer::sum);
            if (hits > 3) {
                return WebFetchTool.fail(input, "\u8be5\u57df\u540d 10 \u5206\u949f\u5185\u5df2\u6293 3 \u4e2a\u9875\u9762\uff08" + host + "\uff09\uff0c\u5148\u7528\u624b\u4e0a\u5df2\u6293\u5230\u7684\u5185\u5bb9\u5224\u65ad\uff1b\u8d44\u6599\u591f\u5c31\u76f4\u63a5\u4fdd\u5b58\uff0c\u4e0d\u591f\u518d\u6362\u522b\u7684\u6765\u6e90\u3002");
            }
            if (WebFetchTool.isAntiScrape(host)) {
                return WebFetchTool.fail(input, "\u53cd\u722c\u7ad9\u70b9\uff0c\u6293\u4e0d\u5230\u6b63\u6587\uff08" + host + "\uff09\u3002\u6539\u7528\u641c\u7d22\u7ed3\u679c\u6458\u8981\u6216\u6362\u6765\u6e90\u3002");
            }
            if (this.reader == null || !this.reader.ready()) {
                return WebFetchTool.fail(input, "TOOL_UNAVAILABLE: \u7f51\u9875\u6293\u53d6\u672a\u914d\u7f6e" + (String)(this.reader == null ? "" : "\uff08" + this.reader.missingHint() + "\uff09") + "\u3002\u4e0d\u8981\u91cd\u8bd5\uff0c\u544a\u8bc9\u7528\u6237\u53bb\u914d\u7f6e\u3002");
            }
            try {
                Map<String, Object> page = this.reader.read(url);
                String content = page == null || page.get("content") == null ? "" : String.valueOf(page.get("content"));
                LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
                out.put("url", url);
                out.put("title", page == null ? null : page.get("title"));
                out.put("content", content.length() <= 8000 ? content : content.substring(0, 8000) + "\u2026");
                out.put("truncated", content.length() > 8000);
                if (content.isBlank()) {
                    out.put("note", "\u9875\u9762\u6ca1\u6709\u53ef\u63d0\u53d6\u6b63\u6587\uff08\u53ef\u80fd\u88ab\u7ad9\u70b9\u62e6\u622a\u6216\u9700\u8981\u767b\u5f55\uff09\u3002\u4e0d\u8981\u636e\u6b64\u63a8\u65ad\u300c\u9875\u9762\u91cc\u6ca1\u6709\u8fd9\u4e2a\u4fe1\u606f\u300d\u3002");
                }
                PAGE_CACHE.put(url, new LinkedHashMap(out));
                URL_FETCHED_AT.put(url, System.currentTimeMillis());
                log.debug("[TOOL-WEB-FETCH] url={} chars={}", (Object)url, (Object)content.length());
                return WebFetchTool.ok(input, out);
            }
            catch (WebSearchException e) {
                return WebFetchTool.fail(input, "\u6293\u53d6\u5931\u8d25 HTTP " + e.getStatus() + "\uff1a" + e.getMessage() + (e.isRetryable() ? "\uff08\u53ef\u7a0d\u540e\u91cd\u8bd5\u4e00\u6b21\uff09" : "\uff08\u8be5\u9875\u9762\u6293\u4e0d\u4e86\uff0c\u6362\u4e00\u4e2a\u6765\u6e90\uff09"));
            }
            catch (Exception e) {
                log.warn("[TOOL-WEB-FETCH] failed: {}", (Object)e.toString());
                return WebFetchTool.fail(input, "\u6293\u53d6\u5931\u8d25\uff1a" + e.getMessage());
            }
        });
    }

    private static ToolResult ok(ToolInput input, Map<String, Object> data) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(true).data(data).build();
    }

    private static ToolResult fail(ToolInput input, String message) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(false).errorMessage(message).build();
    }

    private static String hostOf(String url) {
        try {
            String h = URI.create(url).getHost();
            return h == null ? "" : h.toLowerCase();
        }
        catch (Exception e) {
            return "";
        }
    }

    static boolean isPrivateHost(String host) {
        if (host == null || host.isBlank()) {
            return true;
        }
        return host.equals("localhost") || host.equals("0.0.0.0") || host.endsWith(".local") || host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.matches("^172\\.(1[6-9]|2\\d|3[01])\\..*") || host.startsWith("169.254.");
    }

    static boolean isAntiScrape(String host) {
        return host.contains("linkedin.") || host.contains("facebook.") || host.contains("instagram.") || host.equals("x.com") || host.contains("twitter.") || host.contains("tiktok.");
    }

    @Generated
    public WebFetchTool(PageReader reader) {
        this.reader = reader;
    }
}

