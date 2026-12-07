/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.guardrail;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 护栏装饰器：包住任意 AgentEngine，输入先审、输出再审。
 *
 * <p>BLOCK → 直接返回失败结果，模型不会被调用（省钱、也避免风险内容入上下文）；
 * REWRITE → 用改写后的文本继续，原值不落历史。</p>
 *
 * @author devon
 */
public final class GuardedEngine implements AgentEngine {

    private final AgentEngine delegate;
    private final Guardrail inputGuard;
    private final Guardrail outputGuard;

    public GuardedEngine(AgentEngine delegate, Guardrail inputGuard, Guardrail outputGuard) {
        this.delegate = delegate;
        this.inputGuard = inputGuard == null ? Guardrail.passThrough() : inputGuard;
        this.outputGuard = outputGuard == null ? Guardrail.passThrough() : outputGuard;
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        String text = text(ctx);
        Guardrail.Decision in = inputGuard.check(Guardrail.Stage.INPUT, text);
        if (in.verdict() == Guardrail.Verdict.BLOCK) {
            return CompletableFuture.completedFuture(blocked("输入被拦截：" + in.reason()));
        }
        String effective = in.verdict() == Guardrail.Verdict.REWRITE && in.text() != null ? in.text() : text;

        AgentContext effectiveCtx = AgentContext.builder()
                .taskId(ctx == null ? null : ctx.getTaskId())
                .input(Map.of("text", effective))
                .session(ctx == null ? null : ctx.getSession())
                .toolRegistry(ctx == null ? null : ctx.getToolRegistry())
                .extensions(ctx == null ? null : ctx.getExtensions())
                .build();

        return delegate.execute(agent, effectiveCtx).thenApply(result -> {
            String answer = result.getMessage() == null ? "" : result.getMessage();
            Guardrail.Decision out = outputGuard.check(Guardrail.Stage.OUTPUT, answer);
            if (out.verdict() == Guardrail.Verdict.BLOCK) {
                return blocked("输出被拦截：" + out.reason());
            }
            if (out.verdict() == Guardrail.Verdict.REWRITE && out.text() != null) {
                result.setMessage(out.text());
            }
            return result;
        });
    }

    private AgentResult blocked(String reason) {
        return AgentResult.builder()
                .success(false)
                .message(reason)
                .startedAt(Instant.now())
                .completedAt(Instant.now())
                .build();
    }

    private String text(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }
}
