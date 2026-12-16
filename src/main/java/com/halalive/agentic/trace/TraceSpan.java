/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.Map;

/**
 * 一条 span：run / step / llm / tool / memory / guardrail / eval。
 * 字段对齐 OTel GenAI 语义约定的常用项，便于后续桥接；默认不含正文（脱敏）。
 */
public record TraceSpan(String traceId,
                        String spanId,
                        String parentSpanId,
                        Kind kind,
                        String name,
                        String status,
                        long startEpochMs,
                        long elapsedMs,
                        long promptTokens,
                        long completionTokens,
                        double costMicros,
                        String model,
                        String error,
                        Map<String, Object> attributes) {

    public static final String STATUS_OK = "OK";
    public static final String STATUS_ERROR = "ERROR";

    public enum Kind { RUN, STEP, LLM, TOOL, MEMORY, GUARDRAIL, EVAL }

    public TraceSpan {
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    public boolean isError() {
        return STATUS_ERROR.equals(status);
    }
}
