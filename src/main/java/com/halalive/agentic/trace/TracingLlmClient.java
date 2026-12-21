/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.observe.MetricsSink;
import com.halalive.agentic.orchestration.llm.LlmClient;
import com.halalive.agentic.orchestration.llm.OpenAiLlmClient;
import com.halalive.agentic.protocol.ProtocolLog;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.protocol.functioncalling.PromptFunctionCallingModel;
import com.halalive.agentic.protocol.functioncalling.ToolCallingMode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型调用装饰器：对每次 complete/completeStream 开一个 LLM 子 span，
 * 同时落协议底层日志（{@code protocol.log}）与协议指标（{@code agent_protocol_llm_*}）。
 * 没有 TraceScope 时跳过 span，但协议日志与指标照常记录（可观察性不依赖采样）。
 */
public final class TracingLlmClient implements LlmClient {

    private final FunctionCallingModel delegate;
    private final MetricsSink metrics;

    public TracingLlmClient(FunctionCallingModel delegate) {
        this(delegate, null);
    }

    public TracingLlmClient(FunctionCallingModel delegate, MetricsSink metrics) {
        this.delegate = delegate;
        this.metrics = metrics;
    }

    public FunctionCallingModel delegate() {
        return delegate;
    }

    @Override
    public ChatResponse complete(ChatRequest request) {
        long t0 = System.currentTimeMillis();
        TraceScope scope = TraceScope.current();
        if (scope == null) {
            try {
                ChatResponse resp = delegate.complete(request);
                observe(request, resp, null, System.currentTimeMillis() - t0);
                return resp;
            } catch (RuntimeException e) {
                observe(request, null, e, System.currentTimeMillis() - t0);
                throw e;
            }
        }
        String model = request == null ? null : delegate.resolveModel(request.model());
        try (SpanHandle span = scope.start(TraceSpan.Kind.LLM, "llm." + (model == null ? "unknown" : model))) {
            if (model != null) {
                span.model(model).attr("gen_ai.system", "halalive").attr("gen_ai.request.model", model);
            }
            span.attr("protocol", ProtocolLog.FUNCTION_CALLING)
                    .attr("gen_ai.protocol", ProtocolLog.FUNCTION_CALLING)
                    .attr("gen_ai.tool_calling_mode", modeOf().name());
            if (request != null && request.messages() != null) {
                span.attr("gen_ai.request.message_count", request.messages().size());
            }
            try {
                ChatResponse resp = delegate.complete(request);
                if (resp != null) {
                    span.tokens(resp.promptTokens(), resp.completionTokens())
                            .attr("gen_ai.usage.input_tokens", resp.promptTokens())
                            .attr("gen_ai.usage.output_tokens", resp.completionTokens())
                            .attr("gen_ai.response.tool_call_count",
                                    resp.toolCalls() == null ? 0 : resp.toolCalls().size());
                }
                span.detail(composeDetail(request, resp));
                observe(request, resp, null, System.currentTimeMillis() - t0);
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
                span.detail(composeErrorDetail(request, e));
                observe(request, null, e, System.currentTimeMillis() - t0);
                throw e;
            }
        }
    }

    @Override
    public ChatResponse completeStream(ChatRequest request, StreamListener listener) {
        long t0 = System.currentTimeMillis();
        TraceScope scope = TraceScope.current();
        if (scope == null) {
            try {
                ChatResponse resp = delegate.completeStream(request, listener);
                observe(request, resp, null, System.currentTimeMillis() - t0);
                return resp;
            } catch (RuntimeException e) {
                observe(request, null, e, System.currentTimeMillis() - t0);
                throw e;
            }
        }
        String model = request == null ? null : delegate.resolveModel(request.model());
        try (SpanHandle span = scope.start(TraceSpan.Kind.LLM, "llm." + (model == null ? "unknown" : model))) {
            span.attr("gen_ai.request.stream", true)
                    .attr("protocol", ProtocolLog.FUNCTION_CALLING)
                    .attr("gen_ai.protocol", ProtocolLog.FUNCTION_CALLING)
                    .attr("gen_ai.tool_calling_mode", modeOf().name());
            if (model != null) {
                span.model(model).attr("gen_ai.request.model", model);
            }
            try {
                ChatResponse resp = delegate.completeStream(request, listener);
                if (resp != null) {
                    span.tokens(resp.promptTokens(), resp.completionTokens());
                }
                span.detail(composeDetail(request, resp));
                observe(request, resp, null, System.currentTimeMillis() - t0);
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
                span.detail(composeErrorDetail(request, e));
                observe(request, null, e, System.currentTimeMillis() - t0);
                throw e;
            }
        }
    }

    private ToolCallingMode modeOf() {
        ToolCallingMode mode = delegate.callingMode();
        return mode == null ? ToolCallingMode.NATIVE_TOOLS : mode;
    }

    /** 协议底层日志 + 指标（协议/模式/模型/结果），任何异常吞掉不影响调用。 */
    private void observe(FunctionCallingModel.ChatRequest request, FunctionCallingModel.ChatResponse resp,
                         RuntimeException error, long durationMs) {
        try {
            String model = request == null ? null : delegate.resolveModel(request.model());
            ToolCallingMode mode = modeOf();
            String outcome = error == null ? "ok" : "error";

            // 标准实现（模板模拟 / OpenAI 原生）在模型层已按每笔调用打好协议日志，这里只为历史/自定义实现兜底
            if (!(delegate instanceof PromptFunctionCallingModel) && !(delegate instanceof OpenAiLlmClient)) {
                ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, mode.name().toLowerCase(), request, resp, model,
                        durationMs, error);
            }
            if (metrics != null) {
                Map<String, String> tags = new LinkedHashMap<>();
                tags.put("protocol", ProtocolLog.FUNCTION_CALLING);
                tags.put("mode", mode.name().toLowerCase());
                tags.put("model", model == null || model.isBlank() ? "unknown" : model);
                tags.put("outcome", outcome);
                metrics.count("agent_protocol_llm_calls_total", tags, 1);
                Map<String, String> msTags = new LinkedHashMap<>(tags);
                msTags.remove("outcome");
                metrics.observe("agent_protocol_llm_ms", msTags, durationMs);
            }
        } catch (RuntimeException ignored) {
            // 可观察性失败不影响模型调用
        }
    }

    private Map<String, Object> composeDetail(FunctionCallingModel.ChatRequest request, FunctionCallingModel.ChatResponse resp) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", request == null ? null : delegate.resolveModel(request.model()));
        payload.put("temperature", request == null ? null : request.temperature());
        List<Map<String, Object>> msgs = new ArrayList<>();
        if (request != null && request.messages() != null) {
            for (FunctionCallingModel.Message m : request.messages()) {
                Map<String, Object> mm = new LinkedHashMap<>();
                mm.put("role", m.role());
                mm.put("content", m.content() == null ? "" : Redactor.summary(m.content(), DetailSanitizer.MAX_STRING));
                if (m.toolCallId() != null) {
                    mm.put("toolCallId", m.toolCallId());
                }
                if (m.toolCalls() != null && !m.toolCalls().isEmpty()) {
                    mm.put("toolCalls", m.toolCalls());
                }
                msgs.add(mm);
            }
        }
        payload.put("messages", msgs);
        if (request != null && request.tools() != null) {
            List<String> toolNames = new ArrayList<>();
            request.tools().forEach(t -> toolNames.add(t.getName()));
            payload.put("tools", toolNames);
        }
        if (resp != null) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("content", resp.content() == null ? "" : Redactor.summary(resp.content(), DetailSanitizer.MAX_STRING));
            r.put("toolCalls", resp.toolCalls() == null ? List.of() : resp.toolCalls());
            r.put("promptTokens", resp.promptTokens());
            r.put("completionTokens", resp.completionTokens());
            payload.put("response", r);
        }
        return payload;
    }

    private Map<String, Object> composeErrorDetail(FunctionCallingModel.ChatRequest request, RuntimeException e) {
        Map<String, Object> payload = composeDetail(request, null);
        payload.put("error", e == null ? null : e.getClass().getSimpleName() + ": " + e.getMessage());
        return payload;
    }
}
