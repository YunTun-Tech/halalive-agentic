/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

import java.util.ArrayList;
import java.util.List;

/**
 * 基准门禁：把报告和阈值比一次，给出可否合并 + 具体原因。
 *
 * <pre>
 * GateResult gate = BenchmarkGate.evaluate(report, BenchmarkThresholds.defaults());
 * if (!gate.passed()) throw new IllegalStateException(gate.reason());
 * </pre>
 *
 * <p>纯函数，不读写外部状态——方便在 CI、单测、后台"试跑"三处复用同一套判定。</p>
 *
 * @author devon
 */
public final class BenchmarkGate {

    /** 判定结果。 */
    public record GateResult(boolean passed, List<String> reasons) {

        public String reason() {
            return passed ? "ok" : String.join("; ", reasons);
        }
    }

    private BenchmarkGate() {
    }

    public static GateResult evaluate(BenchmarkReport report, BenchmarkThresholds thresholds) {
        List<String> reasons = new ArrayList<>();

        if (report.passRate() < thresholds.minPassRate()) {
            reasons.add(String.format("passRate %.2f < %.2f", report.passRate(), thresholds.minPassRate()));
        }
        if (report.p95Ms() > thresholds.maxP95Ms()) {
            reasons.add(String.format("p95 %.0fms > %dms", report.p95Ms(), thresholds.maxP95Ms()));
        }
        if (thresholds.maxAvgMs() > 0 && report.avgMs() > thresholds.maxAvgMs()) {
            reasons.add(String.format("avg %.0fms > %dms", report.avgMs(), thresholds.maxAvgMs()));
        }
        for (BenchmarkReport.Row row : report.rows()) {
            if (row.error() != null && row.error().startsWith("missing:")) {
                reasons.add(row.caseId() + " " + row.error());
            }
        }
        return new GateResult(reasons.isEmpty(), List.copyOf(reasons));
    }
}
