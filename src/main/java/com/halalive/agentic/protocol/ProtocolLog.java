/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.trace.TraceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 四类标准协议的独立底层日志：四种协议打进同一个 {@code protocol.log}，每条带 traceId，
 * 正文按该协议的规范格式序列化（单行 JSON）。
 *
 * <p>logger 名固定为 {@value #LOGGER_NAME}；每行以 {@code [protocol=...]} 开头便于 grep，后面紧跟单行 JSON：</p>
 * <ul>
 *   <li>function_calling：OpenAI {@code /v1/chat/completions} 帧（request: model/messages/tools/tool_choice；
 *       response: choices[].message.content + tool_calls + usage）；</li>
 *   <li>tool_calling：本地工具调用帧（request: tool/arguments；response: success/data/error）；</li>
 *   <li>mcp：MCP JSON-RPC 2.0 帧（request: {jsonrpc,id,method:"tools/call",params:{name,arguments}}；
 *       response: {jsonrpc,id,result:{content:[{type:"text",text}],isError}}）；</li>
 *   <li>a2a：A2A JSON-RPC 2.0 帧（request: {jsonrpc,id,method,params}；response: {jsonrpc,id,result|error}）。</li>
 * </ul>
 *
 * <p>traceId 取当前 {@link TraceScope}（没有时退回 MDC 的 traceId，再退回 "-"）；JSON 内同时带 {@code traceId} 字段，
 * logback 模式里也有 {@code %X{traceId}} 列。</p>
 *
 * @author devon
 */
public final class ProtocolLog {

    /** logback 单独文件对应的 logger 名：com.halalive.agentic.protocol → protocol.log。 */
    public static final String LOGGER_NAME = "com.halalive.agentic.protocol";

    public static final String FUNCTION_CALLING = "function_calling";
    public static final String TOOL_CALLING = "tool_calling";
    public static final String MCP = "mcp";
    public static final String A2A = "a2a";

    private static final Logger log = LoggerFactory.getLogger(LOGGER_NAME);
    private static final ObjectMapper M = new ObjectMapper();

    private ProtocolLog() {
    }

    /** 模型调用（function calling）：按 OpenAI chat/completions 规范格式记录 request + response。 */
    public static void llm(String protocol, String mode, FunctionCallingModel.ChatRequest request,
                           FunctionCallingModel.ChatResponse response, String model,
                           long durationMs, RuntimeException error) {
        if (!log.isInfoEnabled()) return;
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("protocol", protocol);
        root.put("op", "chat.completions");
        root.put("traceId", traceId());
        root.put("mode", mode);
        root.put("request", openAiRequest(model, request));
        if (response != null) {
            root.put("response", openAiResponse(response));
        }
        root.put("elapsed_ms", durationMs);
        root.put("outcome", error == null ? "ok" : "error");
        if (error != null) {
            root.put("error", error.getClass().getSimpleName() + ": " + error.getMessage());
        }
        emit(protocol, root);
    }

    /**
     * 工具调用：本地工具按 tool_calling 帧；MCP 工具按 JSON-RPC 2.0 {@code tools/call} 帧。
     *
     * @param protocol {@link #TOOL_CALLING} 或 {@link #MCP}
     * @param data     工具结果 data（成功时）
     */
    public static void tool(String protocol, String toolName, Map<String, Object> arguments,
                            boolean success, Object data, String errorMessage, long durationMs) {
        if (!log.isInfoEnabled()) return;
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("protocol", protocol);
        root.put("traceId", traceId());
        if (MCP.equals(protocol)) {
            String id = "mcp-" + UUID.randomUUID().toString().substring(0, 8);
            root.put("op", "tools/call");
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("jsonrpc", "2.0");
            req.put("id", id);
            req.put("method", "tools/call");
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("name", toolName);
            params.put("arguments", arguments == null ? Map.of() : arguments);
            req.put("params", params);
            root.put("request", req);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("jsonrpc", "2.0");
            resp.put("id", id);
            Map<String, Object> result = new LinkedHashMap<>();
            List<Map<String, Object>> content = new ArrayList<>();
            Map<String, Object> text = new LinkedHashMap<>();
            text.put("type", "text");
            Object payload = success ? data : errorMessage;
            text.put("text", payload == null ? "" : stringify(payload));
            content.add(text);
            result.put("content", content);
            result.put("isError", !success);
            resp.put("result", result);
            root.put("response", resp);
        } else {
            root.put("op", "tool_call");
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("tool", toolName);
            req.put("arguments", arguments == null ? Map.of() : arguments);
            root.put("request", req);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", success);
            if (success) {
                resp.put("data", data);
            } else {
                resp.put("error", errorMessage);
            }
            root.put("response", resp);
        }
        root.put("elapsed_ms", durationMs);
        root.put("outcome", success ? "ok" : "error");
        emit(protocol, root);
    }

    /** A2A 调用：按 A2A 的 JSON-RPC 2.0 帧记录（method 如 {@code message/send}、{@code tasks/get}）。 */
    public static void a2a(String method, String remote, Map<String, Object> params,
                           Map<String, Object> result, long durationMs, String outcome, String error) {
        if (!log.isInfoEnabled()) return;
        String id = "a2a-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("protocol", A2A);
        root.put("op", method);
        root.put("traceId", traceId());
        if (remote != null) root.put("remote", remote);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", method);
        req.put("params", params == null ? Map.of() : params);
        root.put("request", req);
        if (result != null || error != null) {
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("jsonrpc", "2.0");
            resp.put("id", id);
            if (result != null) {
                resp.put("result", result);
            } else {
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("code", -32000);
                err.put("message", error);
                resp.put("error", err);
            }
            root.put("response", resp);
        }
        if (durationMs >= 0) root.put("elapsed_ms", durationMs);
        if (outcome != null) root.put("outcome", outcome);
        emit(A2A, root);
    }

    /** 协议层告警（解析失败、纠错重试、MCP/A2A 异常等），落 WARN 并进 error.log。 */
    public static void warn(String protocol, String op, String message) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("protocol", protocol);
        root.put("level", "WARN");
        root.put("op", op);
        root.put("traceId", traceId());
        root.put("message", message);
        log.warn("[protocol={}] {}", protocol, json(root));
    }

    /** 按工具定义判断协议归属：MCP 工具（metadata 带 mcp.server）算 mcp，其余算 tool_calling。 */
    public static String protocolOf(ToolDefinition def) {
        if (def != null && def.getMetadata() != null && def.getMetadata().get("mcp.server") != null) {
            return MCP;
        }
        return TOOL_CALLING;
    }

    /** 当前 traceId：TraceScope → MDC("traceId") → "-"。 */
    public static String traceId() {
        try {
            TraceScope scope = TraceScope.current();
            if (scope != null && scope.traceId() != null && !scope.traceId().isBlank()) {
                return scope.traceId();
            }
        } catch (RuntimeException ignored) {
            // 忽略并退回 MDC
        }
        String mdc = MDC.get("traceId");
        return mdc == null || mdc.isBlank() ? "-" : mdc;
    }

    private static void emit(String protocol, Map<String, Object> root) {
        log.info("[protocol={}] {}", protocol, json(root));
    }

    // ==================== OpenAI chat/completions 帧构造 ====================

    private static Map<String, Object> openAiRequest(String model, FunctionCallingModel.ChatRequest request) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("model", model);
        List<Map<String, Object>> msgs = new ArrayList<>();
        if (request != null && request.messages() != null) {
            for (FunctionCallingModel.Message m : request.messages()) {
                Map<String, Object> msg = new LinkedHashMap<>();
                msg.put("role", m.role() == null ? "user" : m.role());
                msg.put("content", m.content() == null ? "" : m.content());
                if (m.hasToolCalls()) {
                    List<Map<String, Object>> calls = new ArrayList<>();
                    for (FunctionCallingModel.ToolCall c : m.toolCalls()) {
                        calls.add(openAiToolCall(c));
                    }
                    msg.put("tool_calls", calls);
                }
                if (m.toolCallId() != null) {
                    msg.put("tool_call_id", m.toolCallId());
                }
                msgs.add(msg);
            }
        }
        req.put("messages", msgs);
        if (request != null) {
            req.put("temperature", request.temperature());
            if (request.tools() != null && !request.tools().isEmpty()) {
                List<Map<String, Object>> tools = new ArrayList<>();
                for (ToolDefinition d : request.tools()) {
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", d.getName());
                    fn.put("description", d.getDescription() == null ? "" : d.getDescription());
                    fn.put("parameters", toolParameters(d));
                    Map<String, Object> t = new LinkedHashMap<>();
                    t.put("type", "function");
                    t.put("function", fn);
                    tools.add(t);
                }
                req.put("tools", tools);
                req.put("tool_choice", "auto");
            }
        }
        return req;
    }

    private static Map<String, Object> openAiToolCall(FunctionCallingModel.ToolCall c) {
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", c.name());
        fn.put("arguments", json(c.arguments() == null ? Map.of() : c.arguments()));
        Map<String, Object> one = new LinkedHashMap<>();
        one.put("id", c.id());
        one.put("type", "function");
        one.put("function", fn);
        return one;
    }

    private static Map<String, Object> openAiResponse(FunctionCallingModel.ChatResponse resp) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> choices = new ArrayList<>();
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", resp.content() == null ? "" : resp.content());
        if (resp.hasToolCalls()) {
            List<Map<String, Object>> calls = new ArrayList<>();
            for (FunctionCallingModel.ToolCall c : resp.toolCalls()) {
                calls.add(openAiToolCall(c));
            }
            message.put("tool_calls", calls);
        }
        choice.put("message", message);
        choice.put("finish_reason", resp.hasToolCalls() ? "tool_calls" : "stop");
        choices.add(choice);
        out.put("choices", choices);
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("prompt_tokens", resp.promptTokens());
        usage.put("completion_tokens", resp.completionTokens());
        usage.put("total_tokens", resp.promptTokens() + resp.completionTokens());
        out.put("usage", usage);
        return out;
    }

    /** 工具输入 schema：inputSchemaJson 优先；为空时用旧的 parameters 列表拼最小 object schema。 */
    private static Map<String, Object> toolParameters(ToolDefinition d) {
        if (d.getInputSchemaJson() != null && !d.getInputSchemaJson().isBlank()) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = M.readValue(d.getInputSchemaJson(), Map.class);
                return parsed;
            } catch (Exception ignored) {
                // 回退最小 schema
            }
        }
        Map<String, Object> props = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        if (d.getParameters() != null) {
            for (ToolDefinition.ParameterDef p : d.getParameters()) {
                Map<String, Object> spec = new LinkedHashMap<>();
                spec.put("type", p.getType() == null || p.getType().isBlank() ? "string" : p.getType());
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

    private static String stringify(Object o) {
        return o instanceof String s ? s : json(o);
    }

    private static String json(Object o) {
        try {
            return M.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }
}
