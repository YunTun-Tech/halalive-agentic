/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.bench;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.eval.EvalAssertions;
import com.halalive.agentic.eval.EvalDataset;
import com.halalive.agentic.eval.EvalReport;
import com.halalive.agentic.eval.Evaluator;
import com.halalive.agentic.orchestration.AgentEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基准测试：同一批用例跑一个智能体，出通过率与耗时分布。
 *
 * <p>已统一到 {@link Evaluator} 内核（并发/超时/会话隔离/95%CI），本类只负责
 * 把老的 {@link BenchmarkCase} 适配成评估用例并映射回 {@link BenchmarkReport}。
 * 新代码请直接用 {@link #runCases(AgentEngine, Agent, List, Evaluator.Options)}。</p>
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

    /** @param repeats 每条用例重复次数（全过才算过，降低抖动） */
    public BenchmarkRunner(int repeats) {
        this.repeats = Math.max(1, repeats);
    }

    public BenchmarkReport run(AgentEngine engine, Agent agent, List<BenchmarkCase> cases) {
        long t0 = System.currentTimeMillis();
        List<EvalDataset.Case> evalCases = new ArrayList<>();
        Map<String, String> expectById = new LinkedHashMap<>();
        for (BenchmarkCase c : cases) {
            List<com.halalive.agentic.eval.Assertion> assertions = c.expectsContent()
                    ? List.of(new EvalAssertions.Contains(c.expectContains(), true)) : List.of();
            evalCases.add(new EvalDataset.Case(c.id(), Map.of("text", c.input() == null ? "" : c.input()),
                    assertions, List.of()));
            if (c.expectsContent()) {
                expectById.put(c.id(), c.expectContains());
            }
        }

        EvalReport eval = new Evaluator().run(engine, agent, new EvalDataset.Dataset("bench", 1, evalCases),
                new Evaluator.Options(repeats, 1, 60_000));

        List<BenchmarkReport.Row> rows = new ArrayList<>();
        List<Long> durations = new ArrayList<>();
        for (EvalReport.Row r : eval.rows()) {
            durations.add(r.elapsedMs());
            String error = mapError(r, expectById.get(r.caseId()));
            rows.add(new BenchmarkReport.Row(r.caseId(), r.passed(), r.elapsedMs(), r.steps(),
                    r.answer(), error, r.promptTokens(), r.completionTokens()));
        }
        return new BenchmarkReport(
                rows,
                eval.total(),
                eval.passed(),
                eval.passRate(),
                eval.avgMs(),
                eval.p50Ms(),
                eval.p95Ms(),
                eval.maxMs(),
                Math.max(eval.elapsedMs(), System.currentTimeMillis() - t0),
                eval.promptTokens(),
                eval.completionTokens());
    }

    /** 新接口：直接跑评估用例，返回完整 EvalReport（含 95%CI、逐条断言失败原因）。 */
    public EvalReport runCases(AgentEngine engine, Agent agent, List<EvalDataset.Case> cases,
                               Evaluator.Options options) {
        return new Evaluator().run(engine, agent, new EvalDataset.Dataset("bench", 1, cases),
                options == null ? Evaluator.Options.defaults() : options);
    }

    private String mapError(EvalReport.Row row, String expectContains) {
        if (row.passed()) {
            return null;
        }
        if (row.failures() != null) {
            for (String f : row.failures()) {
                if (f.startsWith("contains: missing:") && expectContains != null) {
                    return "missing: " + expectContains;
                }
                if (f.startsWith("run failed:")) {
                    return f.substring("run failed:".length()).trim();
                }
                if (f.startsWith("exception:")) {
                    return f.substring("exception:".length()).trim();
                }
            }
        }
        return row.error() != null ? row.error() : "failed";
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
