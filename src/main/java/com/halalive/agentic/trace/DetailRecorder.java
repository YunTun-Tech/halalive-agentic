/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

/** 明细出口（JDBC / 日志 / 内存）。实现必须不抛异常、不阻塞。 */
@FunctionalInterface
public interface DetailRecorder {

    void record(TraceDetail detail);

    static DetailRecorder noop() {
        return detail -> {
        };
    }
}
