/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.Map;

/**
 * 单次执行明细（按需采集）：一个 span 的请求/响应/工具入参出参等正文。
 * payload 已脱敏并按字段截断；不参与指标与判定，只用于复盘。
 */
public record TraceDetail(String traceId,
                          String spanId,
                          String kind,
                          String name,
                          Map<String, Object> payload,
                          long createdEpochMs) {

    public TraceDetail {
        payload = payload == null ? Map.of() : Map.copyOf(payload);
    }
}
