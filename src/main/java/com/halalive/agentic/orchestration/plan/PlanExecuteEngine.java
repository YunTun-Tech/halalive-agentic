/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plan-and-Execute：先规划，再逐步执行，失败带着观察重规划。
 *
 * <p>三个上限防跑飞：总步骤数（默认 12）、重规划次数（默认 2）。</p>
 *
 * <p>取舍：计划可给人看/人审、可并行化、长任务不易跑偏；
 * 代价是首次多一次模型调用，且计划质量决定上限。</p>
 *
 * @author devon
 */
public final class PlanExecuteEngine implements AgentEngine {

    /** 一步的执行记录。 */
    public record StepRecord(String id, String description, String result, boolean success, String error) {
    }

    private final Planner planner;
    private final StepExecutor executor;
    private final SessionMemoryBridge memoryBridge;
    private final int maxSteps;
    private final int maxReplans;
    private final ExecutorService pool;

    public PlanExecuteEngine(Planner planner, StepExecutor executor) {
        this(planner, executor, null, 12, 2);
    }

    public PlanExecuteEngine(Planner planner, StepExecutor executor, SessionMemoryBridge memoryBridge,
                             int maxSteps, int maxReplans) {
        this.planner = planner;
        this.executor = executor;
        this.memoryBridge = memoryBridge;
        this.maxSteps = maxSteps <= 0 ? 12 : maxSteps;
        this.maxReplans = Math.max(0, maxReplans);
        this.pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "agent-plan-" + System.nanoTime() % 1000);
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        return CompletableFuture.supplyAsync(() -> run(agent, ctx), pool);
    }

    private AgentResult run(Agent agent, AgentContext ctx) {
        Instant startedAt = Instant.now();
        String goal = userText(ctx);
        Session session = ctx == null ? null : ctx.getSession();

        if (memoryBridge != null && session != null) {
            try {
                memoryBridge.beforeTurn(session, goal);
            } catch (RuntimeException ignored) {
                // 记忆不可用不阻断
            }
        }

        List<StepRecord> records = new ArrayList<>();
        List<String> observations = new ArrayList<>();
        int replans = 0;
        int executed = 0;
        String answer = null;

        Plan plan = planner.plan(goal, List.of());
        Deque<PlanStep> queue = new ArrayDeque<>(plan.steps());

        while (!queue.isEmpty() && executed < maxSteps) {
            PlanStep step = queue.poll();
            executed++;
            try {
                String result = executor.execute(agent, ctx, step, List.copyOf(observations)).join();
                observations.add("步骤" + step.id() + "：" + result);
                records.add(new StepRecord(step.id(), step.description(), result, true, null));
                answer = result;
            } catch (RuntimeException e) {
                String reason = rootMessage(e);
                records.add(new StepRecord(step.id(), step.description(), null, false, reason));
                observations.add("步骤" + step.id() + "失败：" + reason);
                if (replans >= maxReplans) {
                    return fail("步骤失败且重规划次数用尽：" + reason, startedAt, records, plan);
                }
                replans++;
                plan = planner.plan(goal, List.copyOf(observations));
                queue = new ArrayDeque<>(plan.steps());
                answer = null;
            }
        }

        if (answer == null) {
            return fail(queue.isEmpty() ? "计划为空" : "达到步骤上限（" + maxSteps + "）",
                    startedAt, records, plan);
        }

        if (memoryBridge != null && session != null) {
            try {
                session.addMessage(Session.Message.builder().role("user").content(goal)
                        .timestamp(Instant.now()).build());
                session.addMessage(Session.Message.builder().role("assistant").content(answer)
                        .timestamp(Instant.now()).build());
                memoryBridge.afterTurn(session);
            } catch (RuntimeException ignored) {
                // 记忆失败不影响结果
            }
        }

        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("answer", answer);
        output.put("plan", plan.steps().stream().map(PlanStep::description).toList());
        output.put("steps", records.size());
        output.put("replans", replans);
        output.put("executed", executed);

        return AgentResult.builder()
                .success(true)
                .message(answer)
                .output(output)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    private AgentResult fail(String message, Instant startedAt, List<StepRecord> records, Plan plan) {
        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("plan", plan.steps().stream().map(PlanStep::description).toList());
        output.put("steps", records.size());
        return AgentResult.builder()
                .success(false)
                .message(message)
                .output(output)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    private String userText(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }

    private String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getMessage() == null ? cur.getClass().getSimpleName() : cur.getMessage();
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
