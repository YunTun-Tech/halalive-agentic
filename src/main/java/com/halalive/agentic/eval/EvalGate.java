/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 门禁：纯函数。无 baseline 判绝对阈值；有 baseline 额外判通过率回退与逐例回归。 */
public final class EvalGate {

    public record Result(boolean passed, List<String> reasons) {
        public String reason() {
            return passed ? "ok" : String.join("; ", reasons);
        }
    }

    private EvalGate() {
    }

    public static Result evaluate(EvalReport report, EvalThresholds t) {
        return evaluate(report, t, null);
    }

    public static Result evaluate(EvalReport report, EvalThresholds t, EvalReport baseline) {
        List<String> reasons = new ArrayList<>();
        if (report.passRate() < t.minPassRate()) {
            reasons.add(String.format("passRate %.2f < %.2f", report.passRate(), t.minPassRate()));
        }
        if (report.p95Ms() > t.maxP95Ms()) {
            reasons.add(String.format("p95 %.0fms > %dms", report.p95Ms(), t.maxP95Ms()));
        }
        if (t.maxAvgMs() > 0 && report.avgMs() > t.maxAvgMs()) {
            reasons.add(String.format("avg %.0fms > %dms", report.avgMs(), t.maxAvgMs()));
        }
        if (t.maxCost() > 0 && report.cost(0, 0) > t.maxCost()) {
            reasons.add(String.format("cost %.4f > %.4f", report.cost(0, 0), t.maxCost()));
        }
        for (EvalReport.Row row : report.rows()) {
            if (!row.passed() && row.failures() != null) {
                for (String f : row.failures()) {
                    if (f.startsWith("contains: missing:")) {
                        reasons.add(row.caseId() + " " + f.substring("contains: ".length()));
                    }
                }
            }
        }
        if (baseline != null) {
            double drop = baseline.passRate() - report.passRate();
            if (drop > t.maxRegressionDrop()) {
                reasons.add(String.format("passRate regressed %.2f → %.2f (drop %.2f > %.2f)",
                        baseline.passRate(), report.passRate(), drop, t.maxRegressionDrop()));
            }
            Map<String, Boolean> basePassed = new HashMap<>();
            for (EvalReport.Row r : baseline.rows()) {
                basePassed.put(r.caseId(), r.passed());
            }
            for (EvalReport.Row r : report.rows()) {
                if (Boolean.TRUE.equals(basePassed.get(r.caseId())) && !r.passed()) {
                    reasons.add("regressed case: " + r.caseId());
                }
            }
            if (baseline.p95Ms() > 0 && report.p95Ms() > baseline.p95Ms() * 2 && report.p95Ms() > t.maxP95Ms() / 2) {
                reasons.add(String.format("p95 doubled: %.0fms → %.0fms", baseline.p95Ms(), report.p95Ms()));
            }
        }
        return new Result(reasons.isEmpty(), List.copyOf(reasons));
    }
}
