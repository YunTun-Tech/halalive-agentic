package com.halalive.agentic.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvalGateTest {

    private EvalReport.Row row(String id, boolean passed, long ms) {
        return new EvalReport.Row(id, passed, ms, 1, "ans", passed ? null : "missing",
                passed ? List.of() : List.of("contains: missing: x"), 10, 5);
    }

    private EvalReport report(long ms, EvalReport.Row... rows) {
        return EvalReport.of("d", List.of(rows), ms);
    }

    @Test
    void passesWhenWithinThresholds() {
        EvalReport r = report(100, row("c1", true, 100), row("c2", true, 200));
        assertTrue(EvalGate.evaluate(r, EvalThresholds.defaults()).passed());
    }

    @Test
    void reportsEachThresholdViolation() {
        EvalReport r = report(7000, row("c1", true, 7000), row("c2", false, 7000));
        EvalGate.Result g = EvalGate.evaluate(r, new EvalThresholds(0.9, 1000, 1000, 0.05, -1));
        assertFalse(g.passed());
        String reason = g.reason();
        assertTrue(reason.contains("passRate"), reason);
        assertTrue(reason.contains("p95"), reason);
        assertTrue(reason.contains("avg"), reason);
        assertTrue(reason.contains("c2 missing: x"), reason);
    }

    @Test
    void baselineDiffFlagsRegressedCaseAndDrop() {
        EvalReport baseline = report(100, row("c1", true, 100), row("c2", true, 100));
        EvalReport candidate = report(100, row("c1", true, 100), row("c2", false, 100));
        EvalGate.Result g = EvalGate.evaluate(candidate, EvalThresholds.lenient(), baseline);
        assertFalse(g.passed());
        assertTrue(g.reason().contains("regressed case: c2"), g.reason());
        assertTrue(g.reason().contains("passRate regressed"), g.reason());

        EvalGate.Result relaxed = EvalGate.evaluate(candidate,
                new EvalThresholds(0.5, 15000, 8000, 0.6, -1), baseline);
        assertFalse(relaxed.passed(), "逐例回归不因总通过率阈值放宽而消失");
        assertTrue(relaxed.reason().contains("regressed case: c2"));
        assertFalse(relaxed.reason().contains("passRate regressed"));
    }
}
