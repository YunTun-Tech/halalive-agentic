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
import com.halalive.agentic.web.api.ResearchQuery;
import com.halalive.agentic.web.service.WebResearchService;
import com.halalive.agentic.web.tool.ToolRunBudget;
import com.halalive.agentic.web.tool.WebSearchTool;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@AgenticTool(name="web_search_read", description="Broad search + read in ONE call: search the web, rank by quality, then return the actual page text of the top results (Search with need_content, Fetch only when the text is missing)", displayName="\u8054\u7f51\u641c\u7d22\u5e76\u8bfb\u53d6", displayDescription="\u6cdb\u641c\u7d22\u4e00\u6b21\u62ff\u5230\u547d\u4e2d\u6e05\u5355\u4e0e\u524d\u51e0\u6761\u6b63\u6587\uff08\u641c\u7d22\u5e26\u6b63\u6587\uff0c\u7f3a\u6b63\u6587\u624d\u6293\u9875\u9762\uff09", tags={"web", "research"})
public class WebSearchReadTool
implements Tool {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(WebSearchReadTool.class);
    private static final String LOG_TAG = "[TOOL-WEB-SEARCH-READ]";
    private final WebResearchService research;
    private final ToolRunBudget budget;

    @Override
    public ToolDefinition getDefinition() {
        return ToolDefinition.builder().name("web_search_read").description("Search the web AND read the top pages in one call. Use it for broad discovery (find buyers / suppliers / competitors, check what a company does) when you need actual page text, not just snippets. Returns rows: {title, url, domain, sourceType, quality, rerankScore, authority, summary, read:{status, chars, content}}. read.status: INLINE (text came with the search, no extra fetch) / FETCHED / BLOCKED / EMPTY / SKIPPED. quality=HIGH is citable evidence; LOW/UNKNOWN are leads. Do NOT follow this with web_fetch on the same URLs \u2014 they are already read.").parameters(List.of(ToolDefinition.ParameterDef.builder().name("query").type("string").description("Search query (1-128 chars). Supports site:, -site:, lang:, after:, before:, \"exact phrase\" operators, e.g. \"frozen fruit importer\" site:pl lang:pl").required(true).build(), ToolDefinition.ParameterDef.builder().name("count").type("integer").description("How many search rows to return, 1-20 (default 6)").required(false).build(), ToolDefinition.ParameterDef.builder().name("readTop").type("integer").description("How many of the top rows to read as full text, 0-5 (default 3). 0 = search only").required(false).build(), ToolDefinition.ParameterDef.builder().name("oriQuestion").type("string").description("The original question you are answering, helps search intent").required(false).build())).tags(Set.of("web", "research")).requiresApproval(false).build();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> args = input.getArguments();
            String query = WebSearchTool.normQuery(args.get("query"));
            if (query.isEmpty()) {
                return WebSearchReadTool.fail(input, "query is required");
            }
            if (!this.budget.acquire(input.getSessionId())) {
                return WebSearchReadTool.fail(input, "\u672c\u6b21\u4efb\u52a1\u641c\u7d22\u6b21\u6570\u5df2\u7528\u5b8c\uff08" + this.budget.max() + " \u6b21\uff09\u3002\u7528\u5df2\u6709\u7ed3\u679c\u4f5c\u7b54\u3002");
            }
            int wanted = WebSearchTool.clamp(WebSearchReadTool.intOf(args.get("count"), 6), 1, 20);
            int readTop = WebSearchTool.clamp(WebSearchReadTool.intOf(args.get("readTop"), 3), 0, 5);
            try {
                ResearchQuery q = new ResearchQuery(query).setCount(wanted).setReadTop(readTop).setOriQuestion(WebSearchReadTool.str(args.get("oriQuestion")));
                WebResearchService.Outcome outcome = this.research.searchAndRead(q);
                LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
                if (outcome.droppedNoise > 0) {
                    out.put("droppedNoise", outcome.droppedNoise);
                }
                if (outcome.droppedLow > 0) {
                    out.put("droppedLowQuality", outcome.droppedLow);
                }
                out.put("query", query);
                out.put("count", outcome.rows.size());
                out.put("requestedCount", wanted);
                out.put("qualityCounts", WebResearchService.qualityCounts(outcome.rows));
                if (outcome.readStats != null) {
                    out.put("readSummary", outcome.readStats.toMap());
                }
                out.put("results", outcome.rows);
                out.put("rankingHint", "\u5df2\u6309 rerankScore+authority \u6392\u5e8f\u5e76\u622a\u5230 count \u6761\uff1bread.content \u662f\u9875\u9762\u539f\u6587\uff0c\u5f15\u8bc1\u636e\u76f4\u63a5\u7528\u5b83\u548c url\u3002quality=HIGH \u53ef\u5f53\u8bc1\u636e\uff0cLOW/UNKNOWN \u53ea\u5f53\u7ebf\u7d22\u3002\u8fd9\u4e9b URL \u5df2\u8bfb\u8fc7\uff0c\u4e0d\u8981\u518d\u5bf9\u540c\u4e00\u4e2a URL \u8c03 web_fetch\u3002");
                log.info("[TOOL-WEB-SEARCH-READ] query='{}' rows={} read={}", new Object[]{query, outcome.rows.size(), outcome.readStats == null ? "none" : outcome.readStats.toMap()});
                return ToolResult.builder().invocationId(input.getInvocationId()).success(true).data(out).build();
            }
            catch (Exception e) {
                log.warn("[TOOL-WEB-SEARCH-READ] failed: {}", (Object)e.toString());
                return WebSearchReadTool.fail(input, "\u641c\u7d22\u5931\u8d25\uff1a" + e.getMessage());
            }
        });
    }

    private static ToolResult fail(ToolInput input, String msg) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(false).errorMessage(msg).build();
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static int intOf(Object v, int def) {
        if (v instanceof Number) {
            Number n = (Number)v;
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v));
        }
        catch (Exception e) {
            return def;
        }
    }

    @Generated
    public WebSearchReadTool(WebResearchService research,
                             @Value("${agentic.web.search.max-per-task:12}") int maxPerTask,
                             @Value("${agentic.web.budget.window-ms:900000}") long windowMs) {
        this.research = research;
        this.budget = new ToolRunBudget(maxPerTask, windowMs);
    }
}

