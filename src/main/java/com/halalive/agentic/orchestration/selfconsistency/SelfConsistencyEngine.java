/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.selfconsistency;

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
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Self-Consistency（自一致性）：同一问题独立采样 N 次，取多数一致答案。
 *
 * <pre>
 * 采样 3~5 次（temperature 高一点）
 *   → 归一化（去空白、转小写、去标点）
 *   → 多数票
 *   → 无多数：返回最长答案并标 agreement &lt; 1
 * </pre>
 *
 * <p>适用：分类、判定、结论型问题（"这个客户是不是进口商"、"HS 编码归哪一类"）。
 * 不适用：创作、开放式回答——多样性本身就是价值，投票会抹平。</p>
 *
 * <p>成本 = N 次调用，默认 3；结果里回传全部样本，便于人工复核分歧。</p>
 *
 * @author devon
 */
public final class SelfConsistencyEngine implements AgentEngine {

    private final FunctionCallingModel llm;
    private final SessionMemoryBridge memoryBridge;
    private final int samples;
    private final double temperature;
    private final ExecutorService pool;

    public SelfConsistencyEngine(FunctionCallingModel llm) {
        this(llm, null, 3, 0.8);
    }

    public SelfConsistencyEngine(FunctionCallingModel llm, SessionMemoryBridge memoryBridge, int samples, double temperature) {
        this.llm = llm;
        this.memoryBridge = memoryBridge;
        this.samples = samples <= 0 ? 3 : samples;
        this.temperature = temperature;
        this.pool = EngineSupport.pool("agent-consistency", 3);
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

        List<String> answers = new ArrayList<>();
        int promptTokens = 0;
        int completionTokens = 0;
        for (int i = 0; i < samples; i++) {
            FunctionCallingModel.ChatResponse resp = llm.complete(new FunctionCallingModel.ChatRequest(
                    agent.getModel(),
                    List.of(new FunctionCallingModel.Message("system", system),
                            new FunctionCallingModel.Message("user", goal)),
                    List.of(), temperature));
            answers.add(resp == null || resp.content() == null ? "" : resp.content().trim());
            if (resp != null) {
                promptTokens += resp.promptTokens();
                completionTokens += resp.completionTokens();
            }
        }

        String answer = majority(answers);
        long agree = answers.stream().filter(a -> normalize(a).equals(normalize(answer))).count();
        double agreement = samples == 0 ? 0 : (double) agree / samples;

        EngineSupport.exit(memoryBridge, session, goal, answer);

        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("answer", answer);
        output.put("agreement", agreement);
        output.put("samples", answers);
        output.put("promptTokens", promptTokens);
        output.put("completionTokens", completionTokens);
        output.put("totalTokens", promptTokens + completionTokens);
        return AgentResult.builder()
                .success(true)
                .message(answer)
                .output(output)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    /** 多数票；平票时取最长（信息量最大）。 */
    String majority(List<String> answers) {
        if (answers.isEmpty()) {
            return "";
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, String> original = new LinkedHashMap<>();
        for (String a : answers) {
            String key = normalize(a);
            if (key.isEmpty()) {
                continue;
            }
            counts.merge(key, 1, Integer::sum);
            original.putIfAbsent(key, a);
        }
        if (counts.isEmpty()) {
            return answers.get(0);
        }
        int best = counts.values().stream().max(Integer::compareTo).orElse(1);
        List<String> winners = counts.entrySet().stream()
                .filter(e -> e.getValue() == best)
                .map(Map.Entry::getKey)
                .toList();
        if (winners.size() == 1) {
            return original.get(winners.get(0));
        }
        return winners.stream().map(original::get).max(java.util.Comparator.comparingInt(String::length)).orElse(answers.get(0));
    }

    static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{P}\\p{S}\\s]", "")
                .trim();
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
