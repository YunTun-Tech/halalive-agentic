/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 步骤执行器：一步「怎么算做完」由它决定。
 *
 * <p>默认 {@link ReActStepExecutor} 用 ReAct 跑单步；也可换纯工具执行、人工执行、别的智能体。</p>
 *
 * @author devon
 */
public interface StepExecutor {

    CompletableFuture<String> execute(Agent agent, AgentContext ctx, PlanStep step, List<String> observations);
}
