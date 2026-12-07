/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 轨迹装饰器：包任意 AgentEngine，整轮结束后落一条轨迹。
 *
 * <p>与 MeteredEngine 的分工：指标回答"快不快、有没有错"，
 * 轨迹回答"这一轮到底发生了什么"——两者可以同时套。</p>
 *
 * @author devon
 */
public final class TracingEngine implements AgentEngine {

    private final AgentEngine delegate;
    private final TraceRecorder recorder;
    private final String agentId;
    private final String mode;

    public TracingEngine(AgentEngine delegate, TraceRecorder recorder, String agentId, String mode) {
        this.delegate = delegate;
        this.recorder = recorder == null ? TraceRecorder.noop() : recorder;
        this.agentId = agentId;
        this.mode = mode;
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        long t0 = System.currentTimeMillis();
        String input = text(ctx);
        String sessionId = sessionId(ctx);

        return delegate.execute(agent, ctx)
                .thenApply(result -> {
                    record(result, input, sessionId, t0, null);
                    return result;
                })
                .exceptionally(error -> {
                    record(null, input, sessionId, t0, error);
                    throw new java.util.concurrent.CompletionException(error);
                });
    }

    public AgentEngine delegate() {
        return delegate;
    }

    private void record(AgentResult result, String input, String sessionId, long t0, Throwable error) {
        try {
            List<AgentTrace.ToolCallTrace> tools = new ArrayList<>();
            int steps = 0;
            long prompt = 0;
            long completion = 0;
            String output = "";
            boolean success = false;
            String message = null;

            if (result != null) {
                success = result.isSuccess();
                output = result.getMessage() == null ? "" : result.getMessage();
                message = result.isSuccess() ? null : result.getMessage();
                if (result.getToolCalls() != null) {
                    for (AgentResult.ToolCallRecord c : result.getToolCalls()) {
                        tools.add(new AgentTrace.ToolCallTrace(c.getToolName(), c.isSuccess(), c.getErrorMessage()));
                    }
                }
                if (result.getOutput() != null) {
                    steps = intOf(result.getOutput().get("steps"));
                    prompt = longOf(result.getOutput().get("promptTokens"));
                    completion = longOf(result.getOutput().get("completionTokens"));
                }
            } else {
                message = error == null ? "unknown" : String.valueOf(error.getMessage());
            }

            recorder.record(new AgentTrace(
                    UUID.randomUUID().toString(), agentId, mode, sessionId, input, output,
                    steps, List.copyOf(tools), prompt, completion, success, message,
                    t0, System.currentTimeMillis() - t0));
        } catch (RuntimeException ignored) {
            // 轨迹失败不影响执行
        }
    }

    private String text(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }

    private String sessionId(AgentContext ctx) {
        return ctx == null || ctx.getSession() == null || ctx.getSession().getId() == null
                ? null : String.valueOf(ctx.getSession().getId());
    }

    private int intOf(Object v) {
        return v instanceof Number n ? n.intValue() : 0;
    }

    private long longOf(Object v) {
        return v instanceof Number n ? n.longValue() : 0L;
    }
}
