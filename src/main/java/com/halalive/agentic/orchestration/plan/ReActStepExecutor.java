/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.orchestration.AgentEngine;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 默认步骤执行器：每步跑一次 ReAct（带工具、带步数上限）。
 *
 * <p>把之前步骤的结果拼进输入，模型才知道第 3 步该基于第 1、2 步的产出。</p>
 *
 * @author devon
 */
public final class ReActStepExecutor implements StepExecutor {

    private final AgentEngine engine;

    public ReActStepExecutor(AgentEngine engine) {
        this.engine = engine;
    }

    @Override
    public CompletableFuture<String> execute(Agent agent, AgentContext ctx, PlanStep step, List<String> observations) {
        StringBuilder input = new StringBuilder();
        input.append("当前步骤：").append(step.description()).append('\n');
        if (step.expected() != null && !step.expected().isBlank()) {
            input.append("期望产出：").append(step.expected()).append('\n');
        }
        if (observations != null && !observations.isEmpty()) {
            input.append("之前的进展：\n");
            for (String o : observations) {
                input.append("- ").append(o).append('\n');
            }
        }
        AgentContext stepCtx = AgentContext.builder()
                .input(Map.of("text", input.toString()))
                .session(ctx == null ? null : ctx.getSession())
                .toolRegistry(ctx == null ? null : ctx.getToolRegistry())
                .build();
        return engine.execute(agent, stepCtx).thenApply(r -> r.getMessage() == null ? "" : r.getMessage());
    }
}
