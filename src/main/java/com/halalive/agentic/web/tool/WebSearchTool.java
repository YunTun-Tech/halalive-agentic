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
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.WebResearchService;
import com.halalive.agentic.web.tool.ToolRunBudget;
import java.util.ArrayList;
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
@AgenticTool(name="web_search", description="Search the live web (Google) and return ranked results with url + summary", displayName="\u7f51\u9875\u641c\u7d22", displayDescription="\u8054\u7f51\u641c\u7d22\u516c\u53f8/\u4ea7\u54c1/\u8fdb\u53e3\u4fe1\u606f\uff0c\u8fd4\u56de\u53ef\u5f15\u7528\u7684 URL \u4e0e\u6458\u8981", tags={"web", "research"})
public class WebSearchTool
implements Tool {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(WebSearchTool.class);
    private static final String LOG_TAG = "[TOOL-WEB-SEARCH]";
    private static final int SUMMARY_MAX = 900;
    private static final int CONTENT_MAX = 2000;
    private static final int MAX_SEARCH_PER_RUN = 6;
    private final WebResearchService research;
    private final ToolRunBudget budget;

    @Override
    public ToolDefinition getDefinition() {
        return ToolDefinition.builder().name("web_search").description("Search the web and get real URLs with summaries. Use it BEFORE writing an outreach message when you need to verify what the company does, which products it imports, or whether a claim is true. Supports operators: site:, -site:, lang:, after:, before:, \"exact phrase\". Every fact you put into the copy must come from the CRM context or from a result returned here \u2014 cite the url in the draft's reasonJson. Results are ranked by rerankScore (0-3, >=1.5 good) + authority (0-4, >=3 highly authoritative) and tagged quality=HIGH|NORMAL|LOW|UNKNOWN: cite HIGH as evidence, treat LOW/UNKNOWN as leads only (open the page with web_fetch before relying on it).").parameters(List.of(ToolDefinition.ParameterDef.builder().name("query").type("string").description("Search query (1-128 chars). Add site:/lang:/after: operators when useful").required(true).build(), ToolDefinition.ParameterDef.builder().name("count").type("integer").description("How many results to return, 1-50 (default 8). You get the best N by quality, not the first N \u2014 the tool over-fetches and filters noise/low-score rows").required(false).build(), ToolDefinition.ParameterDef.builder().name("needContent").type("boolean").description("Also return page content (slower, costs one Search request anyway)").required(false).build(), ToolDefinition.ParameterDef.builder().name("oriQuestion").type("string").description("The original question you are answering, helps search intent").required(false).build())).tags(Set.of("web", "research")).requiresApproval(false).build();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> args = input.getArguments();
            String query = WebSearchTool.normQuery(args.get("query"));
            if (query.isEmpty()) {
                return WebSearchTool.err(input, "query is required");
            }
            if (!this.budget.acquire(input.getSessionId())) {
                return WebSearchTool.err(input, "\u672c\u6b21\u4efb\u52a1\u641c\u7d22\u6b21\u6570\u5df2\u7528\u5b8c\uff08" + this.budget.max() + " \u6b21\uff09\u3002\u7528\u5df2\u6709\u7ed3\u679c\u4f5c\u7b54\uff0c\u4e0d\u8981\u518d\u641c\u3002");
            }
            int wanted = WebSearchTool.clamp(WebSearchTool.intOf(args.get("count"), 8), 1, 50);
            boolean needContent = WebSearchTool.boolOf(args.get("needContent"));
            try {
                ResearchQuery q = new ResearchQuery(query).setCount(wanted).setNeedContent(needContent).setOriQuestion(WebSearchTool.str(args.get("oriQuestion")));
                WebResearchService.Outcome outcome = this.research.search(q);
                ArrayList<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
                for (Map<String, Object> row : outcome.rows) {
                    LinkedHashMap<String, Object> slim = new LinkedHashMap<String, Object>(row);
                    Object inline = slim.remove("_inline");
                    if (needContent && inline != null && !String.valueOf(inline).isBlank()) {
                        slim.put("content", WebResearchService.trim(String.valueOf(inline), 2000));
                    }
                    rows.add(slim);
                }
                LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
                if (outcome.droppedNoise > 0) {
                    out.put("dropped", outcome.droppedNoise);
                    out.put("droppedReason", "\u5df2\u5254\u9664 B2B \u5e73\u53f0/\u884c\u4e1a\u62a5\u544a\u7c7b\u7ed3\u679c\uff08alibaba/1688/made-in-china \u7b49\uff09");
                }
                if (outcome.droppedLow > 0) {
                    out.put("droppedLowQuality", outcome.droppedLow);
                    out.put("droppedLowQualityReason", "\u7efc\u5408\u8bc4\u5206 < 0.5 \u4e14\u65e0\u6743\u5a01\u6027\uff08authority\uff09\uff0c\u53ef\u4fe1\u5ea6\u4e0d\u8db3");
                }
                out.put("query", query);
                out.put("count", rows.size());
                out.put("requestedCount", wanted);
                out.put("fetchedCount", outcome.fetchedCount);
                if (!rows.isEmpty()) {
                    out.put("qualityCounts", WebResearchService.qualityCounts(rows));
                    out.put("rankingHint", "\u7ed3\u679c\u5df2\u6309 \u7efc\u5408\u8bc4\u5206(rerankScore)+\u6743\u5a01\u6027(authority) \u91cd\u6392\uff1aquality=HIGH \u53ef\u76f4\u63a5\u5f53\u8bc1\u636e\u5f15\u7528\uff08rerankScore\u22651.5 \u6216 authority\u22653\uff09\uff1bNORMAL \u9700\u7ed3\u5408\u9875\u9762\u5185\u5bb9\u5224\u65ad\uff1bLOW / UNKNOWN \u53ea\u5f53\u7ebf\u7d22\uff0c\u5199\u6210\u80cc\u8c03 PASS \u6216\u5199\u8fdb\u6587\u6848\u524d\u5148 web_fetch \u8be5\u9875\u786e\u8ba4\u3002");
                }
                out.put("results", rows);
                if (rows.isEmpty()) {
                    out.put("note", "\u6ca1\u6709\u641c\u7d22\u7ed3\u679c\u3002\u6362\u4e2a\u8bf4\u6cd5\uff0c\u6216\u53bb\u6389 site:/after: \u8fd9\u7c7b\u9650\u5236\u518d\u8bd5\u4e00\u6b21\u3002");
                }
                log.debug("[TOOL-WEB-SEARCH] query='{}' results={}", (Object)query, (Object)rows.size());
                return ToolResult.builder().invocationId(input.getInvocationId()).success(true).data(out).build();
            }
            catch (WebSearchException e) {
                return WebSearchTool.err(input, "\u641c\u7d22\u5931\u8d25 HTTP " + e.getStatus() + "\uff1a" + e.getMessage() + (e.isRetryable() ? "\uff08\u53ef\u7a0d\u540e\u91cd\u8bd5\u4e00\u6b21\uff09" : "\uff08\u4e0d\u8981\u539f\u6837\u91cd\u8bd5\uff0c\u5148\u6539\u67e5\u8be2\u6216\u68c0\u67e5\u914d\u7f6e\uff09"));
            }
            catch (Exception e) {
                log.warn("[TOOL-WEB-SEARCH] failed: {}", (Object)e.toString());
                return WebSearchTool.err(input, "\u641c\u7d22\u5931\u8d25\uff1a" + e.getMessage());
            }
        });
    }

    static String normQuery(Object raw) {
        String query;
        String string = query = raw == null ? "" : String.valueOf(raw).trim();
        if (query.length() <= 128) {
            return query;
        }
        int cut = query.lastIndexOf(32, 128);
        return (cut > 60 ? query.substring(0, cut) : query.substring(0, 128)).trim();
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static ToolResult err(ToolInput input, String message) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(false).errorMessage(message).build();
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

    private static boolean boolOf(Object v) {
        return v != null && ("true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v)));
    }

    @Generated
    public WebSearchTool(WebResearchService research,
                         @Value("${agentic.web.search.max-per-task:12}") int maxPerTask,
                         @Value("${agentic.web.budget.window-ms:900000}") long windowMs) {
        this.research = research;
        this.budget = new ToolRunBudget(maxPerTask, windowMs);
    }
}

