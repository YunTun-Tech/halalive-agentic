/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一个进行中的 span。close() 时计算耗时并上报；重复 close 幂等。
 * 用法：try (SpanHandle h = scope.start(TraceSpan.Kind.TOOL, "tool.search")) { ... h.attr(...); h.error(...); }
 */
public final class SpanHandle implements AutoCloseable {

    private final TraceScope scope;
    private final String spanId;
    private final String parentSpanId;
    private final TraceSpan.Kind kind;
    private final String name;
    private final long startMs;
    private final Map<String, Object> attrs = new LinkedHashMap<>();
    private long promptTokens;
    private long completionTokens;
    private double costMicros;
    private String model;
    private String error;
    private boolean closed;

    SpanHandle(TraceScope scope, String spanId, String parentSpanId, TraceSpan.Kind kind, String name) {
        this.scope = scope;
        this.spanId = spanId;
        this.parentSpanId = parentSpanId;
        this.kind = kind;
        this.name = name;
        this.startMs = System.currentTimeMillis();
    }

    public SpanHandle attr(String key, Object value) {
        if (key != null && value != null) {
            attrs.put(key, value);
        }
        return this;
    }

    public SpanHandle tokens(long prompt, long completion) {
        this.promptTokens = Math.max(0, prompt);
        this.completionTokens = Math.max(0, completion);
        return this;
    }

    public SpanHandle costMicros(double cost) {
        this.costMicros = Math.max(0, cost);
        return this;
    }

    public SpanHandle model(String model) {
        this.model = model;
        return this;
    }

    public SpanHandle error(String error) {
        this.error = error;
        return this;
    }

    public SpanHandle error(Throwable t) {
        this.error = t == null ? "unknown" : t.getClass().getSimpleName() + ": " + t.getMessage();
        return this;
    }

    /** 记录该 span 的执行明细（仅 trace 开启明细采集时落库）。 */
    public SpanHandle detail(java.util.Map<String, Object> payload) {
        scope.capture(spanId, kind, name, payload);
        return this;
    }

    public String spanId() {
        return spanId;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        scope.finish(this);
    }

    TraceSpan toSpan(String traceId, long now) {
        String status = error == null ? TraceSpan.STATUS_OK : TraceSpan.STATUS_ERROR;
        return new TraceSpan(traceId, spanId, parentSpanId, kind, name, status, startMs,
                Math.max(0, now - startMs), promptTokens, completionTokens, costMicros,
                model, error == null ? null : Redactor.clip(error, 512), Map.copyOf(attrs));
    }

    String spanIdOf() {
        return spanId;
    }
}
