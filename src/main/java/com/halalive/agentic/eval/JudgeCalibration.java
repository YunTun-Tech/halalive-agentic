/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import java.util.List;

/** 人工标注与 judge 判定的口径一致性：agreement + Cohen's kappa。 */
public final class JudgeCalibration {

    public record Result(int n, double agreement, double kappa) {
    }

    private JudgeCalibration() {
    }

    public static Result calc(List<Boolean> human, List<Boolean> judge) {
        if (human == null || judge == null || human.size() != judge.size()) {
            throw new IllegalArgumentException("human and judge labels must have same size");
        }
        int n = human.size();
        if (n == 0) {
            return new Result(0, 0, 0);
        }
        int agree = 0;
        int hTrue = 0;
        int jTrue = 0;
        for (int i = 0; i < n; i++) {
            boolean h = Boolean.TRUE.equals(human.get(i));
            boolean j = Boolean.TRUE.equals(judge.get(i));
            if (h == j) {
                agree++;
            }
            if (h) {
                hTrue++;
            }
            if (j) {
                jTrue++;
            }
        }
        double po = (double) agree / n;
        double ph = (double) hTrue / n;
        double pj = (double) jTrue / n;
        double pe = ph * pj + (1 - ph) * (1 - pj);
        double kappa = Math.abs(1 - pe) < 1e-12 ? (po >= 1.0 ? 1.0 : 0.0) : (po - pe) / (1 - pe);
        return new Result(n, po, kappa);
    }
}
