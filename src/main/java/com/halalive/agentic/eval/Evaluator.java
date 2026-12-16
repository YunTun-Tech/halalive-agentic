/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.session.Session;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** 数据集评估器：并发/逐例超时/会话隔离之下的 repeats × cases 执行。 */
public final class Evaluator {

    public record Options(int repeats, int concurrency, long timeoutMs) {
        public Options {
            repeats = Math.max(1, repeats);
            concurrency = Math.max(1, concurrency);
            timeoutMs = timeoutMs <= 0 ? 60_000 : timeoutMs;
        }

        public static Options defaults() {
            return new Options(1, 1, 60_000);
        }
    }

    public EvalReport run(AgentEngine engine, Agent agent, EvalDataset.Dataset dataset) {
        return run(engine, agent, dataset, Options.defaults());
    }

    public EvalReport run(AgentEngine engine, Agent agent, EvalDataset.Dataset dataset, Options options) {
        long t0 = System.currentTimeMillis();
        int threads = Math.min(options.concurrency(), Math.max(1, dataset.cases().size()));
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "agentic-eval");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<EvalReport.Row>> futures = new ArrayList<>();
            for (EvalDataset.Case c : dataset.cases()) {
                futures.add(pool.submit(() -> runCase(engine, agent, c, options)));
            }
            List<EvalReport.Row> rows = new ArrayList<>();
            for (Future<EvalReport.Row> f : futures) {
                try {
                    rows.add(f.get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("eval interrupted", e);
                } catch (ExecutionException e) {
                    throw new IllegalStateException("eval case crashed", e.getCause());
                }
            }
            return EvalReport.of(dataset.key(), rows, System.currentTimeMillis() - t0);
        } finally {
            pool.shutdownNow();
        }
    }

    private EvalReport.Row runCase(AgentEngine engine, Agent agent, EvalDataset.Case c, Options options) {
        boolean passed = true;
        List<String> failures = new ArrayList<>();
        String answer = "";
        int steps = 0;
        int prompt = 0;
        int completion = 0;
        long elapsed = 0;
        String error = null;

        for (int r = 0; r < options.repeats() && passed; r++) {
            long s = System.currentTimeMillis();
            try {
                AgentContext ctx = AgentContext.builder()
                        .input(c.input() == null ? Map.of() : c.input())
                        .session(Session.builder().build())
                        .extensions(new LinkedHashMap<>())
                        .build();
                AgentResult res = engine.execute(agent, ctx)
                        .orTimeout(options.timeoutMs(), TimeUnit.MILLISECONDS).join();
                elapsed += System.currentTimeMillis() - s;
                if (res == null || !res.isSuccess()) {
                    passed = false;
                    error = res == null ? "null result" : res.getMessage();
                    failures.add("run failed: " + error);
                    break;
                }
                EvalContext ec = new EvalContext(res, elapsed, c.input() == null ? Map.of() : c.input());
                answer = ec.answer();
                steps += ec.steps();
                prompt += intOf(res, "promptTokens");
                completion += intOf(res, "completionTokens");
                for (Assertion a : c.assertions()) {
                    AssertionResult ar = a.check(ec);
                    if (!ar.passed()) {
                        passed = false;
                        failures.add(a.type() + ": " + ar.message());
                    }
                }
            } catch (Exception e) {
                passed = false;
                elapsed += System.currentTimeMillis() - s;
                error = rootMessage(e);
                failures.add("exception: " + error);
            }
        }
        return new EvalReport.Row(c.id(), passed, elapsed, steps, answer, error, List.copyOf(failures), prompt, completion);
    }

    private static int intOf(AgentResult r, String key) {
        if (r == null || r.getOutput() == null) {
            return 0;
        }
        Object v = r.getOutput().get(key);
        return v instanceof Number n ? n.intValue() : 0;
    }

    private static String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getClass().getSimpleName() + ": " + cur.getMessage();
    }
}
