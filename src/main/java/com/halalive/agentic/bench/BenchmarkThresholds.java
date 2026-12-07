/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

/**
 * 基准门禁阈值：CI 里用它决定「这次改动能不能合」。
 *
 * @param minPassRate 最低通过率（0–1）
 * @param maxP95Ms    P95 耗时上限
 * @param maxAvgMs    平均耗时上限（0 = 不限制）
 *
 * @author devon
 */
public record BenchmarkThresholds(double minPassRate, long maxP95Ms, long maxAvgMs) {

    public static BenchmarkThresholds defaults() {
        return new BenchmarkThresholds(0.9, 5000, 3000);
    }

    public static BenchmarkThresholds lenient() {
        return new BenchmarkThresholds(0.7, 15000, 8000);
    }
}
