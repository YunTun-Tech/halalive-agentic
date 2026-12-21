/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.reflection;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.EngineSupport;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Reflection（反思）模式：草稿 → 自评 → 修订，直到合格或用尽轮数。
 *
 * <pre>
 * draft   = LLM(instruction + input)
 * critique= LLM(评审提示 + draft)      → "OK" 视为合格
 * revise  = LLM(修订提示 + draft + critique)
 * </pre>
 *
 * <p>适用：对外文案、报价说明、合规表述这类"写得对"比"写得出"更重要的输出。
 * 代价是 N+1 次模型调用，因此只给需要它的 Agent 开，不要全局默认。</p>
 *
 * <p>评审器可以替换（{@link Critic}），下一步就能接规则护栏（禁用词/认证表述）。</p>
 *
 * @author devon
 */
public final class ReflectionEngine implements AgentEngine {

    /** 评审器：返回 "OK" 表示通过，否则返回问题清单。 */
    public interface Critic {
        String review(String goal, String draft);
    }

    /** 修订器：根据评审意见改稿。 */
    public interface Reviser {
        String revise(String goal, String draft, String critique);
    }

    private final Critic critic;
    private final Reviser reviser;
    private final FunctionCallingModel drafter;
    private final SessionMemoryBridge memoryBridge;
    private final int maxRounds;
    private final double temperature;
    private final ExecutorService pool;

    public ReflectionEngine(FunctionCallingModel llm, String model) {
        this(defaultCritic(llm, model), defaultReviser(llm, model), llm, null, 2, 0.2);
    }

    /** 默认评审器 + 修订器 + 记忆桥：业务侧的标准装配入口。 */
    public static ReflectionEngine withDefaults(FunctionCallingModel llm, String model,
                                                SessionMemoryBridge bridge,
                                                int maxRounds, double temperature) {
        return new ReflectionEngine(defaultCritic(llm, model), defaultReviser(llm, model),
                llm, bridge, maxRounds, temperature);
    }

    public ReflectionEngine(Critic critic, Reviser reviser, FunctionCallingModel drafter,
                            SessionMemoryBridge memoryBridge, int maxRounds, double temperature) {
        this.critic = critic;
        this.reviser = reviser;
        this.drafter = drafter;
        this.memoryBridge = memoryBridge;
        this.maxRounds = maxRounds <= 0 ? 2 : maxRounds;
        this.temperature = temperature;
        this.pool = EngineSupport.pool("agent-reflect", 2);
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        return CompletableFuture.supplyAsync(() -> run(agent, ctx), pool);
    }

    private AgentResult run(Agent agent, AgentContext ctx) {
        Instant startedAt = Instant.now();
        Session session = ctx == null ? null : ctx.getSession();
        String goal = EngineSupport.userText(ctx);
        String memory = EngineSupport.enter(memoryBridge, session, goal);

        String system = agent.getInstructions() == null ? "" : agent.getInstructions();
        if (!memory.isBlank()) {
            system = system + "\n\n" + memory;
        }
        int[] tokens = new int[2];
        String draft = complete(agent.getModel(), system, goal, tokens);
        List<String> critiques = new ArrayList<>();
        int rounds = 0;

        while (rounds < maxRounds) {
            String critique = critic.review(goal, draft);
            if (critique == null || critique.trim().startsWith("OK")) {
                break;
            }
            critiques.add(critique);
            draft = reviser.revise(goal, draft, critique);
            // 评审与修订走外部实现，token 只在默认 LLM 实现里可统计；这里不计入，避免虚报
            rounds++;
        }

        EngineSupport.exit(memoryBridge, session, goal, draft);

        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("answer", draft);
        output.put("rounds", rounds);
        output.put("critiques", critiques);
        output.put("promptTokens", tokens[0]);
        output.put("completionTokens", tokens[1]);
        output.put("totalTokens", tokens[0] + tokens[1]);
        return AgentResult.builder()
                .success(true)
                .message(draft)
                .output(output)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    private String complete(String model, String system, String user, int[] tokens) {
        FunctionCallingModel.ChatResponse resp = drafter.complete(new FunctionCallingModel.ChatRequest(
                model,
                List.of(new FunctionCallingModel.Message("system", system),
                        new FunctionCallingModel.Message("user", user)),
                List.of(), temperature));
        if (resp != null) {
            tokens[0] += resp.promptTokens();
            tokens[1] += resp.completionTokens();
        }
        return resp == null || resp.content() == null ? "" : resp.content();
    }

    private static Critic defaultCritic(FunctionCallingModel llm, String model) {
        return (goal, draft) -> {
            FunctionCallingModel.ChatResponse r = llm.complete(new FunctionCallingModel.ChatRequest(model, List.of(
                    new FunctionCallingModel.Message("system", """
                            你是严格的评审员。检查草稿是否达成目标、是否准确、是否越权承诺。
                            合格只回 OK；不合格列出 1-3 条具体问题，不要重写。
                            """),
                    new FunctionCallingModel.Message("user", "目标：" + goal + "\n草稿：" + draft)), List.of(), 0.0));
            return r == null || r.content() == null ? "OK" : r.content();
        };
    }

    private static Reviser defaultReviser(FunctionCallingModel llm, String model) {
        return (goal, draft, critique) -> {
            FunctionCallingModel.ChatResponse r = llm.complete(new FunctionCallingModel.ChatRequest(model, List.of(
                    new FunctionCallingModel.Message("system", "按评审意见修订草稿，保持简洁，只输出修订后的正文。"),
                    new FunctionCallingModel.Message("user", "目标：" + goal + "\n草稿：" + draft
                            + "\n评审意见：" + critique)), List.of(), 0.2));
            return r == null || r.content() == null ? draft : r.content();
        };
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
