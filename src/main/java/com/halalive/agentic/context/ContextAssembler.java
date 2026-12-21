/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.context;

import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * 上下文装配：system + 最近历史 + 当前输入，按预算裁剪。
 *
 * <p>裁剪顺序（先丢最不重要的）：</p>
 * <ol>
 *   <li>工具观察超长 → 截断并标注 {@code …[截断]}</li>
 *   <li>历史从旧到新逐条丢弃，直到放得下或只剩 keepRecentMessages 条</li>
 *   <li>仍超预算 → 截断 system 里的记忆块（保留指令部分）</li>
 * </ol>
 *
 * <p>注意：不做摘要。摘要是 LLM 调用，属于业务决策（也花钱），框架只保证不超窗。</p>
 *
 * @author devon
 */
public final class ContextAssembler {

    /** 装配结果。 */
    public record Assembled(List<FunctionCallingModel.Message> messages, int droppedMessages, int estimatedTokens) {
    }

    private final ContextBudget budget;

    public ContextAssembler(ContextBudget budget) {
        this.budget = budget == null ? ContextBudget.defaults() : budget;
    }

    /**
     * @param system  系统提示（含记忆块）
     * @param history 历史消息（按时间升序），通常来自 Session.history
     * @param user    当前用户输入
     */
    public Assembled assemble(String system, List<FunctionCallingModel.Message> history, String user) {
        String sys = system == null ? "" : system;
        List<FunctionCallingModel.Message> kept = new ArrayList<>();
        int dropped = 0;

        List<FunctionCallingModel.Message> recent = history == null ? List.of() : new ArrayList<>(history);
        // 从新到旧挑选
        LinkedList<FunctionCallingModel.Message> chosen = new LinkedList<>();
        int used = TokenEstimator.estimate(sys) + TokenEstimator.estimate(user);
        for (int i = recent.size() - 1; i >= 0; i--) {
            FunctionCallingModel.Message m = clip(recent.get(i));
            int cost = TokenEstimator.estimate(m.content());
            boolean mustKeep = chosen.size() < budget.keepRecentMessages();
            if (!mustKeep && used + cost > budget.maxPromptTokens()) {
                dropped = i + 1;
                break;
            }
            chosen.addFirst(m);
            used += cost;
        }

        if (used > budget.maxPromptTokens()) {
            int userTokens = TokenEstimator.estimate(user);
            int sysTokenBudget = Math.max(200, budget.maxPromptTokens() - userTokens);
            sys = trimSystem(sys, sysTokenBudget);
            used = TokenEstimator.estimate(sys) + userTokens;
        }

        kept.add(new FunctionCallingModel.Message("system", sys));
        kept.addAll(chosen);
        kept.add(new FunctionCallingModel.Message("user", user == null ? "" : user));
        return new Assembled(List.copyOf(kept), dropped, used);
    }

    /** 工具观察按预算截断，避免单条结果撑爆上下文。 */
    public FunctionCallingModel.Message clip(FunctionCallingModel.Message m) {
        if (m == null) {
            return new FunctionCallingModel.Message("user", "");
        }
        String c = m.content() == null ? "" : m.content();
        if (c.length() <= budget.maxToolObservationChars()) {
            return m;
        }
        String clipped = c.substring(0, budget.maxToolObservationChars()) + "…[截断]";
        return new FunctionCallingModel.Message(m.role(), clipped, m.toolCallId(), m.toolCalls());
    }

    /** system 超预算时尽量保留指令前缀（按 token 预算二分截断，不再误用 token/4 当字符数）。 */
    private String trimSystem(String system, int maxTokens) {
        if (TokenEstimator.estimate(system) <= maxTokens) {
            return system;
        }
        int lo = 0;
        int hi = system.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (TokenEstimator.estimate(system.substring(0, mid)) <= maxTokens) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return system.substring(0, lo) + "\n…[记忆块超出预算已截断]";
    }
}
