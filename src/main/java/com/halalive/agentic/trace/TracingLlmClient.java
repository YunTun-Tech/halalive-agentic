/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.orchestration.llm.LlmClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模型调用装饰器：对每次 complete/completeStream 开一个 LLM 子 span。
 * 没有 TraceScope 时直接透传（零开销路径）。
 */
public final class TracingLlmClient implements LlmClient {

    private final LlmClient delegate;

    public TracingLlmClient(LlmClient delegate) {
        this.delegate = delegate;
    }

    public LlmClient delegate() {
        return delegate;
    }

    @Override
    public ChatResponse complete(ChatRequest request) {
        TraceScope scope = TraceScope.current();
        if (scope == null) {
            return delegate.complete(request);
        }
        String model = request == null ? null : delegate.resolveModel(request.model());
        try (SpanHandle span = scope.start(TraceSpan.Kind.LLM, "llm." + (model == null ? "unknown" : model))) {
            if (model != null) {
                span.model(model).attr("gen_ai.system", "halalive").attr("gen_ai.request.model", model);
            }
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
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
                span.detail(composeErrorDetail(request, e));
                throw e;
            }
        }
    }

    @Override
    public ChatResponse completeStream(ChatRequest request, StreamListener listener) {
        TraceScope scope = TraceScope.current();
        if (scope == null) {
            return delegate.completeStream(request, listener);
        }
        String model = request == null ? null : delegate.resolveModel(request.model());
        try (SpanHandle span = scope.start(TraceSpan.Kind.LLM, "llm." + (model == null ? "unknown" : model))) {
            span.attr("gen_ai.request.stream", true);
            if (model != null) {
                span.model(model).attr("gen_ai.request.model", model);
            }
            try {
                ChatResponse resp = delegate.completeStream(request, listener);
                if (resp != null) {
                    span.tokens(resp.promptTokens(), resp.completionTokens());
                }
                span.detail(composeDetail(request, resp));
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
                span.detail(composeErrorDetail(request, e));
                throw e;
            }
        }
    }

    private Map<String, Object> composeDetail(LlmClient.ChatRequest request, LlmClient.ChatResponse resp) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", request == null ? null : delegate.resolveModel(request.model()));
        payload.put("temperature", request == null ? null : request.temperature());
        List<Map<String, Object>> msgs = new ArrayList<>();
        if (request != null && request.messages() != null) {
            for (LlmClient.Message m : request.messages()) {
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

    private Map<String, Object> composeErrorDetail(LlmClient.ChatRequest request, RuntimeException e) {
        Map<String, Object> payload = composeDetail(request, null);
        payload.put("error", e == null ? null : e.getClass().getSimpleName() + ": " + e.getMessage());
        return payload;
    }
}
