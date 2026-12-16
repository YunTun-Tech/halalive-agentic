/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.orchestration.llm.LlmClient;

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
        String model = request == null ? null : request.model();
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
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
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
        String model = request == null ? null : request.model();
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
                return resp;
            } catch (RuntimeException e) {
                span.error(e);
                throw e;
            }
        }
    }
}
