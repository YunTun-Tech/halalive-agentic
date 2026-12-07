/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 基准测试：同一批用例跑一个智能体，出通过率与耗时分布。
 *
 * <p>用途：<b>改 prompt / 换模型 / 调模式</b>前后各跑一次，用数据决定要不要合并。
 * 不是单测替代品——单测验证逻辑，基准验证效果与成本。</p>
 *
 * <p>判定：执行成功 + 回答包含期望片段（大小写不敏感）。</p>
 *
 * @author devon
 */
public final class BenchmarkRunner {

    private final int repeats;

    public BenchmarkRunner() {
        this(1);
    }

    /** @param repeats 每条用例重复次数（取平均，降低抖动） */
    public BenchmarkRunner(int repeats) {
        this.repeats = Math.max(1, repeats);
    }

    public BenchmarkReport run(AgentEngine engine, Agent agent, List<BenchmarkCase> cases) {
        long t0 = System.currentTimeMillis();
        List<BenchmarkReport.Row> rows = new ArrayList<>();
        List<Long> durations = new ArrayList<>();
        int passed = 0;

        for (BenchmarkCase c : cases) {
            long caseStart = System.currentTimeMillis();
            String answer = "";
            String error = null;
            int steps = 0;
            int promptTokens = 0;
            int completionTokens = 0;
            boolean ok = true;

            for (int i = 0; i < repeats && ok; i++) {
                try {
                    AgentResult r = engine.execute(agent, AgentContext.builder()
                            .input(Map.of("text", c.input()))
                            .build()).join();
                    answer = r.getMessage() == null ? "" : r.getMessage();
                    steps = stepsOf(r);
                    promptTokens += intOf(r, "promptTokens");
                    completionTokens += intOf(r, "completionTokens");
                    if (!r.isSuccess()) {
                        ok = false;
                        error = r.getMessage();
                    } else if (c.expectsContent()
                            && !answer.toLowerCase(Locale.ROOT)
                            .contains(c.expectContains().toLowerCase(Locale.ROOT))) {
                        ok = false;
                        error = "missing: " + c.expectContains();
                    }
                } catch (RuntimeException e) {
                    ok = false;
                    error = String.valueOf(e.getMessage());
                }
            }

            long elapsed = System.currentTimeMillis() - caseStart;
            durations.add(elapsed);
            if (ok) {
                passed++;
            }
            rows.add(new BenchmarkReport.Row(c.id(), ok, elapsed, steps, answer, error,
                    promptTokens, completionTokens));
        }

        long totalElapsed = System.currentTimeMillis() - t0;
        long promptTokens = rows.stream().mapToLong(BenchmarkReport.Row::promptTokens).sum();
        long completionTokens = rows.stream().mapToLong(BenchmarkReport.Row::completionTokens).sum();
        return new BenchmarkReport(
                rows,
                cases.size(),
                passed,
                cases.isEmpty() ? 0 : (double) passed / cases.size(),
                avg(durations),
                percentile(durations, 50),
                percentile(durations, 95),
                durations.stream().mapToLong(Long::longValue).max().orElse(0),
                totalElapsed,
                promptTokens,
                completionTokens);
    }

    private int intOf(AgentResult r, String key) {
        if (r.getOutput() == null) {
            return 0;
        }
        Object v = r.getOutput().get(key);
        return v instanceof Number n ? n.intValue() : 0;
    }

    private int stepsOf(AgentResult r) {
        if (r.getOutput() == null) {
            return 0;
        }
        Object steps = r.getOutput().get("steps");
        return steps instanceof Number n ? n.intValue() : 0;
    }

    private double avg(List<Long> values) {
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
}
