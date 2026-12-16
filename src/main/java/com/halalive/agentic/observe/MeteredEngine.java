/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.observe;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.StreamingAgentEngine;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 指标装饰器：包住任意 AgentEngine，记录耗时与结果，不改执行逻辑。
 *
 * <pre>
 * AgentEngine engine = new MeteredEngine(
 *         EngineFactory.create(mode, llm, model, bridge, options),
 *         new ExecutionMetrics(sink), "cs-agent", "REACT");
 * </pre>
 *
 * <p>放在装饰器而不是各引擎里，是为了新增模式时不用重复打点。</p>
 *
 * @author devon
 */
public final class MeteredEngine implements AgentEngine, StreamingAgentEngine {

    private final AgentEngine delegate;
    private final ExecutionMetrics metrics;
    private final String agentId;
    private final String mode;

    public MeteredEngine(AgentEngine delegate, ExecutionMetrics metrics, String agentId, String mode) {
        this.delegate = delegate;
        this.metrics = metrics;
        this.agentId = agentId;
        this.mode = mode;
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        long t0 = System.currentTimeMillis();
        return delegate.execute(agent, ctx).whenComplete((result, error) -> {
            record(t0, result, error);
        });
    }

    @Override
    public CompletableFuture<AgentResult> executeStream(Agent agent, AgentContext ctx, AgentStreamSink sink) {
        if (!(delegate instanceof StreamingAgentEngine streaming)) {
            return execute(agent, ctx).thenApply(r -> {
                if (sink != null && r != null) {
                    if (r.getMessage() != null && !r.getMessage().isEmpty()) {
                        sink.onToken(r.getMessage());
                    }
                    sink.onFinish(r);
                }
                return r;
            });
        }
        long t0 = System.currentTimeMillis();
        return streaming.executeStream(agent, ctx, sink).whenComplete((result, error) -> {
            record(t0, result, error);
        });
    }

    private void record(long t0, AgentResult result, Throwable error) {
        long elapsed = System.currentTimeMillis() - t0;
        if (error != null) {
            Throwable root = error instanceof CompletionException && error.getCause() != null
                    ? error.getCause() : error;
            metrics.record(agentId, mode, null, elapsed, root);
        } else {
            metrics.record(agentId, mode, result, elapsed, null);
        }
    }

    public AgentEngine delegate() {
        return delegate;
    }
}
