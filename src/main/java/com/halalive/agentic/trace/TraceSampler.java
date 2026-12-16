/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

/** 头部采样：决定一次执行是否记录 OK span（ERROR span 由 TraceScope 兜底必留）。 */
public interface TraceSampler {

    boolean sample(String traceId);

    static TraceSampler always() {
        return id -> true;
    }
}
