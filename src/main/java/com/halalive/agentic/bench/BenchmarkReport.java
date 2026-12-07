/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

import java.util.List;

/**
 * 基准报告：逐条结果 + 汇总 + markdown 表格。
 *
 * @param rows      每条用例的执行结果
 * @param total     用例数
 * @param passed    通过数
 * @param passRate  通过率 0–1
 * @param avgMs     平均耗时
 * @param p50Ms     中位耗时
 * @param p95Ms     P95 耗时
 * @param maxMs     最大耗时
 * @param elapsedMs 整轮总耗时
 *
 * @author devon
 */
public record BenchmarkReport(List<Row> rows,
                              int total,
                              int passed,
                              double passRate,
                              double avgMs,
                              double p50Ms,
                              double p95Ms,
                              long maxMs,
                              long elapsedMs,
                              long promptTokens,
                              long completionTokens) {

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    /** 按每千 token 单价估算成本（币种由调用方决定）。 */
    public double cost(double inputPerK, double outputPerK) {
        return promptTokens / 1000.0 * inputPerK + completionTokens / 1000.0 * outputPerK;
    }

    /** 单条结果。 */
    public record Row(String caseId, boolean passed, long elapsedMs, int steps,
                      String answer, String error, int promptTokens, int completionTokens) {

        public int totalTokens() {
            return promptTokens + completionTokens;
        }
    }

    public String toMarkdown() {
        StringBuilder sb = new StringBuilder();
        sb.append("| 用例 | 结果 | 耗时(ms) | 步数 | token | 备注 |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (Row r : rows) {
            String note = r.error() != null ? r.error()
                    : (r.answer() == null ? "" : clip(r.answer(), 40));
            sb.append("| ").append(r.caseId()).append(" | ")
                    .append(r.passed() ? "PASS" : "FAIL").append(" | ")
                    .append(r.elapsedMs()).append(" | ")
                    .append(r.steps()).append(" | ")
                    .append(r.totalTokens()).append(" | ")
                    .append(note.replace('|', '/')).append(" |\n");
        }
        sb.append("\n");
        sb.append("通过 ").append(passed).append("/").append(total)
                .append(" (").append(Math.round(passRate * 100)).append("%)")
                .append(" · avg ").append(Math.round(avgMs)).append("ms")
                .append(" · p50 ").append(Math.round(p50Ms)).append("ms")
                .append(" · p95 ").append(Math.round(p95Ms)).append("ms")
                .append(" · max ").append(maxMs).append("ms")
                .append(" · tokens ").append(totalTokens());
        return sb.toString();
    }

    private String clip(String s, int max) {
        String v = s.replace('\n', ' ').trim();
        return v.length() <= max ? v : v.substring(0, max) + "…";
    }
}
