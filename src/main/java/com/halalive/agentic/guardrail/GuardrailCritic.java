/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.guardrail;

import com.halalive.agentic.orchestration.reflection.ReflectionEngine;

/**
 * 把护栏接到 Reflection 的评审位：合规问题直接当「不通过」退回重写。
 *
 * <pre>
 * ReflectionEngine engine = new ReflectionEngine(
 *         new GuardrailCritic(chain, new LlmCritic(...)), reviser, llm, bridge, 2, 0.2);
 * </pre>
 *
 * <p>先跑确定性规则（快、稳），再过模型评审（识破语义变体）——顺序不能反。</p>
 *
 * @author devon
 */
public final class GuardrailCritic implements ReflectionEngine.Critic {

    private final Guardrail guard;
    private final ReflectionEngine.Critic fallback;

    public GuardrailCritic(Guardrail guard, ReflectionEngine.Critic fallback) {
        this.guard = guard == null ? Guardrail.passThrough() : guard;
        this.fallback = fallback;
    }

    @Override
    public String review(String goal, String draft) {
        Guardrail.Decision d = guard.check(Guardrail.Stage.OUTPUT, draft);
        if (d.verdict() == Guardrail.Verdict.BLOCK) {
            return "不合规：" + d.reason();
        }
        if (d.verdict() == Guardrail.Verdict.REWRITE && d.reason() != null) {
            return "需要改写：" + d.reason();
        }
        return fallback == null ? "OK" : fallback.review(goal, draft);
    }
}
