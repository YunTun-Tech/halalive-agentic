/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

/** 按 traceId 稳定哈希采样：同一 traceId 永远同一结论（不会一半 span 采一半不采）。 */
public final class RatioTraceSampler implements TraceSampler {

    private final double ratio;

    public RatioTraceSampler(double ratio) {
        this.ratio = Math.max(0.0, Math.min(1.0, ratio));
    }

    @Override
    public boolean sample(String traceId) {
        if (ratio >= 1.0) {
            return true;
        }
        if (ratio <= 0.0) {
            return false;
        }
        String id = traceId == null ? "" : traceId;
        long h = Math.abs(((long) id.hashCode() * 2654435761L) % 10000L);
        return h < ratio * 10000.0;
    }
}
