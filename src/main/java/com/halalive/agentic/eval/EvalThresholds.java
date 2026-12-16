/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

/** 评估门禁阈值。maxAvgMs<=0 / maxCost<=0 表示不限制；maxRegressionDrop 是允许的通过率下降绝对值。 */
public record EvalThresholds(double minPassRate, long maxP95Ms, long maxAvgMs,
                             double maxRegressionDrop, double maxCost) {

    public static EvalThresholds defaults() {
        return new EvalThresholds(0.9, 5000, 3000, 0.05, -1);
    }

    public static EvalThresholds lenient() {
        return new EvalThresholds(0.7, 15000, 8000, 0.10, -1);
    }
}
