/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.protocol.ProtocolLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * OpenAI 兼容 {@code /v1/chat/completions} 客户端：支持 function calling、usage 统计、失败重试。
 *
 * <p>覆盖：OpenAI、Azure（显式 endpoint）、通义、Kimi、GLM、vLLM、Ollama、OpenRouter——
 * 它们共用同一套请求/响应帧。</p>
 *
 * <p>与 halalive-text 的分工：那边擅长单轮生成、流式、场景化 prompt 与计量；
 * 这里只需要「一次非流式补全 + 工具调用」，所以不引依赖、直接 HTTP，避免框架反向依赖业务模块。</p>
 *
 * <p>失败策略：429/5xx 指数退避重试（默认 2 次）；仍失败抛 {@link IllegalStateException}，
 * 由上层（引擎/异步超时）降级。</p>
 *
 * <p>标准协议①的原生实现（{@link com.halalive.agentic.protocol.functioncalling.ToolCallingMode#NATIVE_TOOLS}）。</p>
 *
 * @author devon
 */
public final class OpenAiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiLlmClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String endpoint;
    private final String apiKey;
    private final String defaultModel;
    private final Duration timeout;
    private final int maxRetries;
    private final HttpClient client;

    public OpenAiLlmClient(String baseUrl, String apiKey, String defaultModel) {
        this(baseUrl, apiKey, defaultModel, Duration.ofSeconds(30), 2);
    }

    public OpenAiLlmClient(String baseUrl, String apiKey, String defaultModel,
                           Duration timeout, int maxRetries) {
        this.endpoint = resolveEndpoint(baseUrl);
        this.apiKey = apiKey;
        this.defaultModel = defaultModel;
        this.timeout = timeout;
        this.maxRetries = Math.max(0, maxRetries);
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public ChatResponse complete(ChatRequest request) {
        long callStart = System.currentTimeMillis();
        String model = request.model() == null || request.model().isBlank() ? defaultModel : request.model();
        RuntimeException last = null;
        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            long t0 = System.currentTimeMillis();
            log.info("[CS-CHAIN] hop=LLM-REQ model={} msgs={} tools={} temp={} attempt={} endpointHost={}",
                    request.model(),
                    request.messages() == null ? 0 : request.messages().size(),
                    request.tools() == null ? 0 : request.tools().size(),
                    request.temperature(), attempt, hostOf(endpoint));
            try {
                ChatResponse r = call(request);
                log.info("[CS-CHAIN] hop=LLM-RESP attempt={} httpMs={} promptTokens={} completionTokens={} contentChars={} toolCalls={}",
                        attempt, System.currentTimeMillis() - t0, r.promptTokens(), r.completionTokens(),
                        r.content() == null ? 0 : r.content().length(),
                        r.toolCalls() == null ? 0 : r.toolCalls().size());
                ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "native_tools", request, r, model,
                        System.currentTimeMillis() - callStart, null);
                return r;
            } catch (RetryableException e) {
                last = e;
                long backoff = 200L * (attempt + 1);
                log.warn("[CS-CHAIN] hop=LLM-RETRY attempt={} backoffMs={} err={}",
                        attempt, backoff, clip(e.getMessage(), 300));
                sleep(backoff);
            }
        }
        log.error("[CS-CHAIN] hop=LLM-ERR attempts={} err={}", maxRetries + 1,
                last == null ? "llm call failed" : clip(last.getMessage(), 300));
        RuntimeException failure = last == null ? new IllegalStateException("llm call failed") : last;
        ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "native_tools", request, null, model,
                System.currentTimeMillis() - callStart, failure);
        throw failure;
    }

    @Override
    public ChatResponse completeStream(ChatRequest request, StreamListener listener) {
        long callStart = System.currentTimeMillis();
        String model = request.model() == null || request.model().isBlank() ? defaultModel : request.model();
        try {
            Map<String, Object> payload = payload(request);
            payload.put("stream", true);
            payload.put("stream_options", Map.of("include_usage", true));
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload)));
            if (apiKey != null && !apiKey.isBlank()) {
                rb.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<InputStream> resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() / 100 != 2) {
                String body = new String(resp.body().readAllBytes());
                throw new IllegalStateException("llm http " + resp.statusCode() + ": " + body);
            }
            ChatResponse parsed = readSse(resp.body(), listener);
            listener.onComplete(parsed);
            ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "native_tools", request, parsed, model,
                    System.currentTimeMillis() - callStart, null);
            return parsed;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            listener.onError(e);
            throw new IllegalStateException("llm stream interrupted", e);
        } catch (RuntimeException e) {
            ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "native_tools", request, null, model,
                    System.currentTimeMillis() - callStart, e);
            listener.onError(e);
            throw e;
        } catch (Exception e) {
            listener.onError(e);
            throw new IllegalStateException("llm stream failed: " + endpoint, e);
        }
    }

    /** 解析 SSE：content 边到边推，tool_calls 按 index 拼接片段，usage 由最后一帧给出。 */
    private ChatResponse readSse(InputStream in, StreamListener listener) throws Exception {
        StringBuilder content = new StringBuilder();
        Map<Integer, StringBuilder> argBufs = new TreeMap<>();
        Map<Integer, String> names = new TreeMap<>();
        Map<Integer, String> ids = new TreeMap<>();
        int[] usage = new int[2];

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) {
                    continue;
                }
                JsonNode chunk = MAPPER.readTree(data);
                JsonNode delta = chunk.path("choices").path(0).path("delta");
                String piece = delta.path("content").isMissingNode() || delta.path("content").isNull()
                        ? "" : delta.path("content").asText("");
                if (!piece.isEmpty()) {
                    content.append(piece);
                    listener.onDelta(piece);
                }
                for (JsonNode tc : delta.path("tool_calls")) {
                    int idx = tc.path("index").asInt(0);
                    ids.putIfAbsent(idx, tc.path("id").asText("call-" + idx));
                    JsonNode fn = tc.path("function");
                    if (!fn.path("name").asText("").isEmpty()) {
                        names.put(idx, fn.path("name").asText(""));
                    }
                    if (!fn.path("arguments").asText("").isEmpty()) {
                        argBufs.computeIfAbsent(idx, k -> new StringBuilder())
                                .append(fn.path("arguments").asText(""));
                    }
                }
                JsonNode u = chunk.path("usage");
                if (!u.isMissingNode() && !u.isNull()) {
                    usage[0] = u.path("prompt_tokens").asInt(usage[0]);
                    usage[1] = u.path("completion_tokens").asInt(usage[1]);
                }
            }
        }

        List<ToolCall> calls = new ArrayList<>();
        for (Map.Entry<Integer, StringBuilder> e : argBufs.entrySet()) {
            int idx = e.getKey();
            String args = e.getValue().toString();
            Map<String, Object> argMap;
            try {
                argMap = args.isBlank() ? Map.of() : MAPPER.readValue(args, Map.class);
            } catch (Exception ex) {
                argMap = Map.of("_raw", args);
            }
            calls.add(new ToolCall(ids.getOrDefault(idx, "call-" + idx),
                    names.getOrDefault(idx, ""), argMap));
        }
        return new ChatResponse(content.toString(), calls, usage[0], usage[1]);
    }

    private ChatResponse call(ChatRequest request) {
        try {
            String body = MAPPER.writeValueAsString(payload(request));
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (apiKey != null && !apiKey.isBlank()) {
                rb.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 429 || resp.statusCode() >= 500) {
                log.error("[CS-CHAIN] hop=LLM-HTTP status={} body={}", resp.statusCode(), clip(resp.body(), 300));
                throw new RetryableException("llm http " + resp.statusCode() + ": " + resp.body());
            }
            if (resp.statusCode() / 100 != 2) {
                log.error("[CS-CHAIN] hop=LLM-HTTP status={} body={}", resp.statusCode(), clip(resp.body(), 300));
                throw new IllegalStateException("llm http " + resp.statusCode() + ": " + resp.body());
            }
            return parse(resp.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("[CS-CHAIN] hop=LLM-ERR reason=interrupted endpointHost={}", hostOf(endpoint));
            throw new IllegalStateException("llm interrupted", e);
        } catch (RetryableException e) {
            throw e;
        } catch (IllegalStateException e) {
            throw e;   // 4xx 等业务错误保留原始信息，便于上层判断
        } catch (Exception e) {
            log.error("[CS-CHAIN] hop=LLM-ERR endpointHost={} err={}", hostOf(endpoint), e.toString(), e);
            throw new IllegalStateException("llm call failed: " + endpoint, e);
        }
    }

    Map<String, Object> payload(ChatRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        String model = request.model() == null || request.model().isBlank() ? defaultModel : request.model();
        payload.put("model", model);
        payload.put("messages", messages(request.messages()));
        payload.put("temperature", request.temperature());
        if (request.tools() != null && !request.tools().isEmpty()) {
            payload.put("tools", tools(request.tools()));
            payload.put("tool_choice", "auto");
        }
        return payload;
    }

    private List<Map<String, Object>> messages(List<Message> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Message m : messages) {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("role", m.role());
            msg.put("content", m.content() == null ? "" : m.content());
            if (m.hasToolCalls()) {
                List<Map<String, Object>> calls = new ArrayList<>();
                for (ToolCall c : m.toolCalls()) {
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", c.name());
                    fn.put("arguments", toJson(c.arguments()));
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("id", c.id());
                    one.put("type", "function");
                    one.put("function", fn);
                    calls.add(one);
                }
                msg.put("tool_calls", calls);
            }
            if (m.toolCallId() != null) {
                msg.put("tool_call_id", m.toolCallId());
            }
            out.add(msg);
        }
        return out;
    }

    private String toJson(Map<String, Object> args) {
        try {
            return MAPPER.writeValueAsString(args == null ? Map.of() : args);
        } catch (Exception e) {
            return "{}";
        }
    }

    private List<Map<String, Object>> tools(List<ToolDefinition> defs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ToolDefinition d : defs) {
            Map<String, Object> fn = new LinkedHashMap<>();
            fn.put("name", d.getName());
            fn.put("description", d.getDescription() == null ? "" : d.getDescription());
            fn.put("parameters", parameters(d));
            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("type", "function");
            tool.put("function", fn);
            out.add(tool);
        }
        return out;
    }

    /** inputSchemaJson 优先；否则用 parameters 拼一个最小 object schema。 */
    private Map<String, Object> parameters(ToolDefinition d) {
        if (d.getInputSchemaJson() != null && !d.getInputSchemaJson().isBlank()) {
            try {
                JsonNode node = MAPPER.readTree(d.getInputSchemaJson());
                @SuppressWarnings("unchecked")
                Map<String, Object> map = MAPPER.convertValue(node, Map.class);
                return map;
            } catch (Exception ignored) {
                // 落到下面的最小 schema
            }
        }
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        if (d.getParameters() != null) {
            for (ToolDefinition.ParameterDef p : d.getParameters()) {
                Map<String, Object> spec = new LinkedHashMap<>();
                spec.put("type", jsonType(p.getType()));
                if (p.getDescription() != null) {
                    spec.put("description", p.getDescription());
                }
                props.put(p.getName(), spec);
                if (p.isRequired()) {
                    required.add(p.getName());
                }
            }
        }
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    /**
     * Java 侧习惯写 long / int / double / bool，JSON Schema 只认
     * string / number / integer / boolean / object / array / null。
     * 一旦某个工具的 schema 带了 "long"，模型 API 会整包 400
     * （"Invalid schema for function 'xxx'"），同一次请求里的其它工具全部失效 ——
     * 智能客服就是这么被一个无关的 import_external_content 工具打挂的。
     */
    static String jsonType(String type) {
        if (type == null || type.isBlank()) {
            return "string";
        }
        switch (type.trim().toLowerCase()) {
            case "long":
            case "int":
            case "short":
            case "byte":
            case "bigint":
            case "integer":
                return "integer";
            case "double":
            case "float":
            case "bigdecimal":
            case "number":
                return "number";
            case "bool":
            case "boolean":
                return "boolean";
            case "list":
            case "array":
                return "array";
            case "map":
            case "object":
                return "object";
            default:
                return type.trim();
        }
    }

    @SuppressWarnings("unchecked")
    ChatResponse parse(String body) throws Exception {
        JsonNode root = MAPPER.readTree(body);
        JsonNode choice = root.path("choices").path(0);
        JsonNode message = choice.path("message");
        String content = message.path("content").isNull() ? "" : message.path("content").asText("");

        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode tc : message.path("tool_calls")) {
            String id = tc.path("id").asText("call-" + calls.size());
            JsonNode fn = tc.path("function");
            String name = fn.path("name").asText("");
            String args = fn.path("arguments").asText("{}");
            Map<String, Object> argMap;
            try {
                argMap = args.isBlank() ? Map.of() : MAPPER.readValue(args, Map.class);
            } catch (Exception e) {
                argMap = Map.of("_raw", args);
            }
            calls.add(new ToolCall(id, name, argMap));
        }

        JsonNode usage = root.path("usage");
        int prompt = usage.path("prompt_tokens").asInt(0);
        int completion = usage.path("completion_tokens").asInt(0);
        return new ChatResponse(content, calls, prompt, completion);
    }

    static String resolveEndpoint(String baseUrl) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.contains("/openai/deployments/") || b.endsWith("/chat/completions")) {
            return b;
        }
        return b.endsWith("/v1") ? b + "/chat/completions" : b + "/v1/chat/completions";
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 只打主机名：endpoint 可能带路径与查询串，日志里不需要。 */
    private static String hostOf(String endpoint) {
        try {
            String h = URI.create(endpoint).getHost();
            return h == null ? "?" : h;
        } catch (Exception e) {
            return "?";
        }
    }

    private static String clip(String s, int n) {
        if (s == null) {
            return "-";
        }
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 可重试错误（429/5xx/网络）。 */
    private static final class RetryableException extends RuntimeException {
        RetryableException(String message) {
            super(message);
        }
    }
}
