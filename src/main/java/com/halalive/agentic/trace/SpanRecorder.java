/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

/**
 * span 出口：内存 / 日志 / JDBC / OTLP。
 * 实现必须不抛异常、不阻塞（框架侧用 AsyncSpanRecorder 兜底）。
 */
@FunctionalInterface
public interface SpanRecorder {

    void record(TraceSpan span);

    static SpanRecorder noop() {
        return span -> {
        };
    }
}
