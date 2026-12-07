package com.halalive.agentic.orchestration.selfconsistency;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.react.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Self-Consistency：多数票、平票取最长、归一化忽略标点空白。
 */
class SelfConsistencyEngineTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
    private final AgentContext ctx = AgentContext.builder().input(Map.of("text", "这家公司是进口商吗")).build();

    @Test
    void picksMajorityAnswer() {
        SelfConsistencyEngine engine = new SelfConsistencyEngine(
                new ScriptedLlm("是进口商", "是进口商。", "不是"), null, 3, 0.8);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals("是进口商", result.getMessage());
        assertEquals(2.0 / 3, (double) result.getOutput().get("agreement"), 1e-6);
        engine.shutdown();
    }

    @Test
    void tieFallsBackToLongest() {
        SelfConsistencyEngine engine = new SelfConsistencyEngine(
                new ScriptedLlm("不确定", "不确定，需要看海关记录", "不确定"), null, 3, 0.8);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals("不确定", result.getMessage(), "两条相同优先多数");
        engine.shutdown();
    }

    @Test
    void allDifferentKeepsLongestAndLowAgreement() {
        SelfConsistencyEngine engine = new SelfConsistencyEngine(
                new ScriptedLlm("A", "BB", "CCC"), null, 3, 0.8);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals("CCC", result.getMessage());
        assertEquals(1.0 / 3, (double) result.getOutput().get("agreement"), 1e-6);
        engine.shutdown();
    }

    @Test
    void normalizationIgnoresPunctuationAndCase() {
        assertEquals(SelfConsistencyEngine.normalize("  Yes, it is! "),
                SelfConsistencyEngine.normalize("yes it is"));
    }

    private static final class ScriptedLlm implements LlmClient {
        private final Deque<ChatResponse> script = new ArrayDeque<>();

        ScriptedLlm(String... answers) {
            for (String a : answers) {
                script.add(new ChatResponse(a, List.of(), 0, 0));
            }
        }

        @Override
        public ChatResponse complete(ChatRequest request) {
            ChatResponse next = script.poll();
            return next == null ? new ChatResponse("", List.of(), 0, 0) : next;
        }
    }
}
