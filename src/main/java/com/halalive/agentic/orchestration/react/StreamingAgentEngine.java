/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.react;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;

import java.util.concurrent.CompletableFuture;

/**
 * 支持流式输出的执行引擎。
 *
 * <p>不放进 {@code AgentEngine} 是为了不强迫所有模式都实现流式——
 * Plan / Workflow 的中间产物本来就不适合逐字推送。</p>
 *
 * @author devon
 */
public interface StreamingAgentEngine {

    /**
     * 事件通过 sink 推送；返回的 Future 在整轮结束时完成（同一结果也会走 sink.onFinish）。
     */
    CompletableFuture<AgentResult> executeStream(Agent agent, AgentContext ctx, AgentStreamSink sink);
}
