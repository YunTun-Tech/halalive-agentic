/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import java.util.ArrayList;
import java.util.List;

/** 评估报告：逐条 + 汇总 + 统计置信区间 + markdown 输出。 */
public record EvalReport(String datasetKey,
                         List<Row> rows,
                         int total,
                         int passed,
                         double passRate,
                         double ciLow,
                         double ciHigh,
                         double avgMs,
                         double p50Ms,
                         double p95Ms,
                         long maxMs,
                         long promptTokens,
                         long completionTokens,
                         long elapsedMs) {

    public record Row(String caseId, boolean passed, long elapsedMs, int steps, String answer,
                      String error, List<String> failures, int promptTokens, int completionTokens) {
        public int totalTokens() {
            return promptTokens + completionTokens;
        }
    }

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    public double cost(double inputPerK, double outputPerK) {
        return promptTokens / 1000.0 * inputPerK + completionTokens / 1000.0 * outputPerK;
    }

    public static EvalReport of(String datasetKey, List<Row> rows, long elapsedMs) {
        int total = rows.size();
        int passed = (int) rows.stream().filter(Row::passed).count();
        double passRate = total == 0 ? 0 : (double) passed / total;
        double[] ci = wilson(passed, total, 1.96);
        List<Long> durations = rows.stream().map(Row::elapsedMs).toList();
        long prompt = rows.stream().mapToLong(Row::promptTokens).sum();
        long completion = rows.stream().mapToLong(Row::completionTokens).sum();
        return new EvalReport(datasetKey, List.copyOf(rows), total, passed, passRate, ci[0], ci[1],
                avg(durations), percentile(durations, 50), percentile(durations, 95),
                durations.stream().mapToLong(Long::longValue).max().orElse(0),
                prompt, completion, elapsedMs);
    }

    static double[] wilson(int passed, int total, double z) {
        if (total <= 0) {
            return new double[]{0, 0};
        }
        double p = (double) passed / total;
        double denom = 1 + z * z / total;
        double center = (p + z * z / (2.0 * total)) / denom;
        double margin = z * Math.sqrt(p * (1 - p) / total + z * z / (4.0 * total * total)) / denom;
        return new double[]{Math.max(0, center - margin), Math.min(1, center + margin)};
    }

    static double avg(List<Long> values) {
        return values.isEmpty() ? 0 : values.stream().mapToLong(Long::longValue).average().orElse(0);
    }

    static double percentile(List<Long> values, int p) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compareTo);
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    public String toMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("| 用例 | 结果 | 耗时(ms) | 步数 | token | 备注 |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (Row r : rows) {
            String note = r.error() != null ? r.error()
                    : (r.failures().isEmpty() ? clip(r.answer(), 40) : String.join("; ", r.failures()));
            sb.append("| ").append(r.caseId()).append(" | ")
                    .append(r.passed() ? "PASS" : "FAIL").append(" | ")
                    .append(r.elapsedMs()).append(" | ")
                    .append(r.steps()).append(" | ")
                    .append(r.totalTokens()).append(" | ")
                    .append(note.replace("|", "/").replace("\n", " ")).append(" |\n");
        }
        sb.append("\n通过 ").append(passed).append("/").append(total)
                .append(" (").append(Math.round(passRate * 100)).append("%)")
                .append(" · 95%CI [").append(Math.round(ciLow * 100)).append("%, ")
                .append(Math.round(ciHigh * 100)).append("%]")
                .append(" · avg ").append(Math.round(avgMs)).append("ms")
                .append(" · p50 ").append(Math.round(p50Ms)).append("ms")
                .append(" · p95 ").append(Math.round(p95Ms)).append("ms")
                .append(" · max ").append(maxMs).append("ms")
                .append(" · tokens ").append(totalTokens());
        return sb.toString();
    }

    private String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        String v = s.replace('\n', ' ').trim();
        return v.length() <= max ? v : v.substring(0, max) + "…";
    }
}
