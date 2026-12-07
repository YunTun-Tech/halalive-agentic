/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

/**
 * 轨迹出口：内存、MySQL、日志、链路追踪任选。
 *
 * <p>打点必须不抛异常、不阻塞——轨迹是旁路证据，不能影响对话。</p>
 *
 * @author devon
 */
@FunctionalInterface
public interface TraceRecorder {

    void record(AgentTrace trace);

    static TraceRecorder noop() {
        return trace -> {
        };
    }
}
