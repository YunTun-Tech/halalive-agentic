package com.halalive.agentic.web.tool;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.capability.AgenticTool;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.web.api.SecretSource;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.service.FetchStats;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

/**
 * DeepSeek「服务端联网研究」工具：把一个问题交给 DeepSeek 模型，由模型自己在服务端
 * 决定何时搜索 / 打开网页 / 阅读链接，返回带引用的最终结论。
 *
 * <p>与 {@code web_search} / {@code web_fetch} 的区别（关键）：那两个是「agent 自己拼」——
 * agent 拿到结构化搜索结果或单页正文，自己判断下一步。本工具是「交给模型研究」——
 * 客户端只发一次对话请求（声明 {@code deepseek_web_search} / {@code deepseek_read_url}
 * 两个服务端工具），搜索和抓取都在 DeepSeek 服务端完成，agent 只收最终答案和引用，
 * 不参与中间检索过程。</p>
 *
 * <p>端点走 OpenAI 兼容的 {@code /chat/completions}（非流式），model 固定 deepseek-flash。</p>
 */
@Component
@AgenticTool(name = "deepseek_research", description = "Hand a research question to DeepSeek's SERVER-SIDE web tools and get a ready-made, cited answer", displayName = "DeepSeek 服务端联网", displayDescription = "把问题交给 DeepSeek 服务端联网搜索+阅读链接，返回带引用的最终结论（区别于自拼检索的 web_search/web_fetch）", tags = {"deepseek", "research"})
public class DeepSeekResearchTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(DeepSeekResearchTool.class);
    private static final String LOG_TAG = "[TOOL-DEEPSEEK-RESEARCH]";

    private final RestTemplate rest;
    private final ObjectMapper objectMapper;
    private final SecretSource secretSource;
    private final String baseUrl;
    private final String configuredKey;
    private final String model;
    private final ToolRunBudget budget;

    public DeepSeekResearchTool(
            RestTemplateBuilder builder,
            ObjectMapper objectMapper,
            SecretSource secretSource,
            @Value("${deepseek.base-url:${agentic.deepseek.base-url:https://api.deepseek.com}}") String baseUrl,
            @Value("${deepseek.api-key:${agentic.deepseek.api-key:}}") String configuredKey,
            @Value("${agentic.deepseek.research-model:deepseek-flash}") String model,
            @Value("${agentic.web.search.max-per-task:12}") int maxPerTask,
            @Value("${agentic.web.budget.window-ms:900000}") long windowMs) {
        this.rest = builder.setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(researchTimeoutSeconds()))
                .build();
        this.objectMapper = objectMapper;
        this.secretSource = secretSource;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.configuredKey = configuredKey;
        this.model = model == null || model.isBlank() ? "deepseek-flash" : model.trim();
        this.budget = new ToolRunBudget(maxPerTask, windowMs);
        log.info("[TOOL-DEEPSEEK-RESEARCH] baseUrl={} model={} keyConfigured={}",
                this.baseUrl, this.model, !apiKey().isEmpty());
    }

    @Override
    public ToolDefinition getDefinition() {
        return ToolDefinition.builder()
                .name("deepseek_research")
                .description("Ask DeepSeek to research an open-ended question using its SERVER-SIDE web tools (deepseek_web_search + deepseek_read_url). The model decides when to search / open pages / read links and returns a final cited answer — you do NOT get structured search rows and page text is NOT returned. Priority rule: for crawling a specific page/URL you already know, use web_fetch(url) FIRST (it calls DeepSeek fetch API with the URL as a parameter); use deepseek_research only for discovery / broad questions when you do not have a target URL (its citations are already read, do not re-fetch unless you need original text as evidence). Returns {answer, citations:[{url,title}], finishReason}. finishReason=content_filter means refused; answer may be empty then.")
                .parameters(List.of(
                        ToolDefinition.ParameterDef.builder().name("question").type("string")
                                .description("The research question. May contain one or more URLs — the model will read them via deepseek_read_url.")
                                .required(true).build(),
                        ToolDefinition.ParameterDef.builder().name("search").type("boolean")
                                .description("Enable deepseek_web_search (default true). Turn off to only read links you give.")
                                .required(false).build(),
                        ToolDefinition.ParameterDef.builder().name("readUrl").type("boolean")
                                .description("Enable deepseek_read_url (default true). Turn off to only search without reading links.")
                                .required(false).build(),
                        ToolDefinition.ParameterDef.builder().name("thinking").type("boolean")
                                .description("Enable thinking for deep research search (default true). Deep thinking search is slower but searches/reads in multiple steps.")
                                .required(false).build(),
                        ToolDefinition.ParameterDef.builder().name("title").type("boolean")
                                .description("Also generate a short conversation title (title.enabled=true). Adds up to 5s latency and the title may be absent; only useful for multi-turn sessions, skip for one-shot research.")
                                .required(false).build()))
                .tags(Set.of("deepseek", "research"))
                .requiresApproval(false)
                .build();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        return WebToolExecutors.supply(() -> {
            Map<String, Object> args = input.getArguments();
            String question = str(args.get("question"));
            if (question == null || question.isBlank()) {
                return fail(input, "question is required");
            }
            if (apiKey().isEmpty()) {
                return fail(input, "TOOL_UNAVAILABLE: 未配置 DeepSeek API Key（deepseek.api-key 或环境变量 DEEPSEEK_API_KEY）。不要重试，告诉用户去配置。");
            }
            if (!budget.acquire(input.getSessionId())) {
                return fail(input, "本次任务联网研究次数已用完（" + budget.max() + " 次 / 15 分钟）。用已有结果作答。");
            }
            boolean search = boolOr(args.get("search"), true);
            boolean readUrl = boolOr(args.get("readUrl"), true);
            boolean thinking = boolOr(args.get("thinking"), true);
            boolean title = boolOr(args.get("title"), false);
            if (!search && !readUrl) {
                return fail(input, "search 与 readUrl 至少要开一个，否则没有可用的服务端工具。");
            }
            try {
                return research(input, question, search, readUrl, thinking, title);
            } catch (WebSearchException e) {
                return fail(input, "研究失败 HTTP " + e.getStatus() + "：" + e.getMessage()
                        + (e.isRetryable() ? "（可稍后重试一次）" : "（检查问题写法或稍后再试）"));
            } catch (Exception e) {
                log.warn("[TOOL-DEEPSEEK-RESEARCH] failed: {}", e.toString());
                String msg = e.getMessage() == null ? "" : e.getMessage();
                String cls = e.getClass().getName();
                if (cls.contains("Timeout") || msg.contains("timed out") || msg.contains("Read timed out") || msg.contains("SocketTimeout")) {
                    return fail(input, "联网研究超时（" + researchTimeoutSeconds() + "s）：问题范围太大或服务端联网慢。请缩小问题/分次查，或改用 web_search_read（返回更快）。");
                }
                return fail(input, "研究失败：" + msg);
            }
        });
    }

    private static int researchTimeoutSeconds() {
        String v = System.getProperty("agentic.web.research-timeout-seconds",
                System.getenv("AGENTIC_WEB_RESEARCH_TIMEOUT_SECONDS"));
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(10, Math.min(300, Integer.parseInt(v.trim())));
            } catch (Exception ignored) {
            }
        }
        return 45;
    }

    private ToolResult research(ToolInput input, String question, boolean search, boolean readUrl, boolean thinking, boolean title) {
        LinkedHashMap<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        List<Map<String, String>> tools = new ArrayList<>();
        if (search) {
            tools.add(Map.of("type", "deepseek_web_search"));
        }
        if (readUrl) {
            tools.add(Map.of("type", "deepseek_read_url"));
        }
        body.put("tools", tools);
        if (thinking) {
            body.put("thinking", Map.of("type", "enabled"));
        }
        if (title) {
            body.put("title", Map.of("enabled", true));
        }
        body.put("messages", List.of(Map.of("role", "user", "content", question)));
        body.put("stream", false);

        long startMs = System.currentTimeMillis();
        Map<String, Object> resp = post("/chat/completions", body);
        long totalMs = System.currentTimeMillis() - startMs;

        // 非流式 OpenAI 兼容响应：choices[0].message.content 是最终答案
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("question", question);
        Object choices = resp.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            out.put("answer", "");
            out.put("citations", List.of());
            out.put("finishReason", "no_choices");
            out.put("note", "DeepSeek 没有返回可解析的回答（可能被服务端拒绝或请求体非法）。不要据此推断“没有答案”，换种问法或检查请求。");
            return ok(input, out);
        }
        Map<?, ?> choice = (Map<?, ?>) ((List<?>) choices).get(0);
        Map<?, ?> message = choice.get("message") instanceof Map ? (Map<?, ?>) choice.get("message") : Map.of();
        recordReadUrlCalls(message, totalMs);
        String answer = message.get("content") == null ? "" : String.valueOf(message.get("content"));
        String reasoning = message.get("reasoning_content") == null ? null : String.valueOf(message.get("reasoning_content"));
        String finishReason = choice.get("finish_reason") == null ? null : String.valueOf(choice.get("finish_reason"));
        String generatedTitle = message.get("title") == null ? null : String.valueOf(message.get("title"));

        out.put("answer", answer);
        out.put("citations", citationsOf(message.get("annotations")));
        out.put("finishReason", finishReason == null ? "" : finishReason);
        if (reasoning != null && !reasoning.isBlank()) {
            out.put("thinking", reasoning);
        }
        if (generatedTitle != null && !generatedTitle.isBlank()) {
            out.put("title", generatedTitle);
        } else if (title) {
            // 文档兜底：拒答/出错时响应不带标题，取问题前若干字符顶上
            out.put("title", question.length() <= 30 ? question : question.substring(0, 30) + "…");
        }
        if (answer == null || answer.isBlank()) {
            if ("content_filter".equals(finishReason)) {
                out.put("note", "DeepSeek 内容审核拒答（finish_reason=content_filter）。换种中性问法再试。");
            } else if ("length".equals(finishReason)) {
                out.put("note", "回答被截断（finish_reason=length）：输出达到最大长度，可把问题拆小或关闭 thinking 重试。");
            } else {
                out.put("note", "回答为空但 finish_reason=" + finishReason + "，不要据此推断结论，换种问法再试。");
            }
        }
        log.info("[TOOL-DEEPSEEK-RESEARCH] question='{}' answerChars={} citations={} finish={}",
                question, answer.length(), ((List<?>) out.get("citations")).size(), finishReason);
        return ok(input, out);
    }

    /** 从 Chat Completions 的 annotations 里抽出 url_citation 引用，去掉 start/end index。 */
    private static List<Map<String, Object>> citationsOf(Object annotations) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!(annotations instanceof List)) {
            return out;
        }
        for (Object a : (List<?>) annotations) {
            if (!(a instanceof Map)) {
                continue;
            }
            Map<?, ?> am = (Map<?, ?>) a;
            if (!"url_citation".equals(am.get("type")) || !(am.get("url_citation") instanceof Map)) {
                continue;
            }
            Map<?, ?> uc = (Map<?, ?>) am.get("url_citation");
            LinkedHashMap<String, Object> c = new LinkedHashMap<>();
            c.put("url", uc.get("url") == null ? "" : String.valueOf(uc.get("url")));
            c.put("title", uc.get("title") == null ? "" : String.valueOf(uc.get("title")));
            out.add(c);
        }
        return out;
    }

    /**
     * 从 Chat Completions 的 server_tool_calls 里统计 deepseek_read_url 调用的成功/失败，
     * 上报 FetchStats.DEEPSEEK_READ_URL。耗时用整个研究请求的总耗时（服务端不暴露单次 read 耗时）。
     */
    private static void recordReadUrlCalls(Map<?, ?> message, long totalMs) {
        Object steps = message.get("server_tool_calls");
        if (!(steps instanceof List)) {
            return;
        }
        for (Object step : (List<?>) steps) {
            if (!(step instanceof Map)) {
                continue;
            }
            Object calls = ((Map<?, ?>) step).get("calls");
            if (!(calls instanceof List)) {
                continue;
            }
            for (Object call : (List<?>) calls) {
                if (!(call instanceof Map)) {
                    continue;
                }
                Map<?, ?> cm = (Map<?, ?>) call;
                if (!"deepseek_read_url".equals(String.valueOf(cm.get("type")))) {
                    continue;
                }
                boolean ok = "completed".equals(String.valueOf(cm.get("status")));
                FetchStats.record(FetchStats.DEEPSEEK_READ_URL, ok, false, totalMs);
            }
        }
    }

    private Map<String, Object> post(String path, Map<String, Object> body) {
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException("请求体序列化失败: " + e.getMessage(), e);
        }
        log.debug("[TOOL-DEEPSEEK-RESEARCH] request {} {}", path, json);
        try {
            HttpHeaders h = new HttpHeaders();
            h.set("Authorization", "Bearer " + apiKey());
            h.set("Content-Type", "application/json");
            String raw = rest.postForObject(baseUrl + path, new HttpEntity<>(json, h), String.class);
            log.debug("[TOOL-DEEPSEEK-RESEARCH] response {} ({} bytes)", path, raw == null ? 0 : raw.length());
            if (raw == null || raw.isBlank()) {
                throw new WebSearchException(0, "DeepSeek 返回空响应", true);
            }
            return objectMapper.readValue(raw, new TypeReference<Map<String, Object>>() {});
        } catch (HttpStatusCodeException e) {
            int code = e.getStatusCode().value();
            boolean retryable = code == 408 || code == 429 || code >= 500;
            throw new WebSearchException(code, errorMessage(e), retryable);
        } catch (WebSearchException e) {
            throw e;
        } catch (Exception e) {
            throw new WebSearchException(0, "调用 DeepSeek /chat/completions 失败: " + e.getMessage(), true);
        }
    }

    private String apiKey() {
        try {
            Optional<String> fromDb = secretSource.get("deepseek.api-key");
            if (fromDb.isPresent() && !fromDb.get().trim().isEmpty()) {
                return fromDb.get().trim();
            }
        } catch (Exception ignored) {
            // 无密钥源时不报错，走环境变量/配置兜底
        }
        String env = System.getenv("DEEPSEEK_API_KEY");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        return configuredKey == null ? "" : configuredKey.trim();
    }

    private static String errorMessage(HttpStatusCodeException e) {
        String body = e.getResponseBodyAsString();
        if (body == null || body.isEmpty()) {
            return e.getStatusText();
        }
        try {
            Map<?, ?> m = new ObjectMapper().readValue(body, new TypeReference<Map<String, Object>>() {});
            Object err = m.get("error");
            if (err instanceof Map && ((Map<?, ?>) err).get("message") != null) {
                return String.valueOf(((Map<?, ?>) err).get("message"));
            }
        } catch (Exception ignored) {
            // 非 JSON 错误体，直接截断返回原文
        }
        return body.length() > 200 ? body.substring(0, 200) : body;
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static boolean boolOr(Object v, boolean def) {
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        return "true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v));
    }

    private static ToolResult ok(ToolInput input, Map<String, Object> data) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(true).data(data).build();
    }

    private static ToolResult fail(ToolInput input, String message) {
        return ToolResult.builder().invocationId(input.getInvocationId()).success(false).errorMessage(message).build();
    }
}
