/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.guardrail;

import java.util.List;

/**
 * 护栏链：按顺序执行，首个 BLOCK 立即终止；REWRITE 串联改写结果。
 *
 * <p>顺序有意义：先做便宜的（长度/空值），再做贵的（模型判定）。
 * 由业务在装配时决定顺序。</p>
 *
 * @author devon
 */
public final class GuardrailChain implements Guardrail {

    private final List<Guardrail> guards;

    public GuardrailChain(List<Guardrail> guards) {
        this.guards = guards == null ? List.of() : List.copyOf(guards);
    }

    @Override
    public Decision check(Stage stage, String text) {
        String current = text;
        String lastReason = null;
        for (Guardrail g : guards) {
            Decision d = g.check(stage, current);
            if (d == null || d.verdict() == Verdict.PASS) {
                continue;
            }
            if (d.verdict() == Verdict.BLOCK) {
                return d;
            }
            current = d.text() == null ? current : d.text();
            lastReason = d.reason() == null ? lastReason : d.reason();
        }
        return current.equals(text) ? Decision.pass() : Decision.rewrite(current, lastReason);
    }

    public int size() {
        return guards.size();
    }
}
