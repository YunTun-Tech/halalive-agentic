package com.halalive.agentic.orchestration.reflection;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.react.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reflection：评审通过即停；有意见则修订后再评。
 */
class ReflectionEngineTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("你是报价助理").build();
    private final AgentContext ctx = AgentContext.builder().input(Map.of("text", "给迪拜客户写报价说明")).build();

    @Test
    void stopsWhenCriticPasses() {
        AtomicInteger drafts = new AtomicInteger();
        LlmClient drafter = request -> {
            drafts.incrementAndGet();
            return new LlmClient.ChatResponse("初稿", List.of(), 0, 0);
        };
        ReflectionEngine engine = new ReflectionEngine(
                (goal, draft) -> "OK", (goal, draft, c) -> "不该调用", drafter, null, 3, 0.2);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals("初稿", result.getMessage());
        assertEquals(0, result.getOutput().get("rounds"));
        assertEquals(1, drafts.get());
        engine.shutdown();
    }

    @Test
    void revisesUntilPassing() {
        AtomicInteger reviews = new AtomicInteger();
        ReflectionEngine.Critic critic = (goal, draft) ->
                reviews.incrementAndGet() == 1 ? "1. 没写单价\n2. 没写有效期" : "OK";
        ReflectionEngine.Reviser reviser = (goal, draft, critique) -> draft + "（已补单价与有效期）";

        ReflectionEngine engine = new ReflectionEngine(
                critic, reviser, request -> new LlmClient.ChatResponse("初稿", List.of(), 0, 0),
                null, 3, 0.2);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals("初稿（已补单价与有效期）", result.getMessage());
        assertEquals(1, result.getOutput().get("rounds"));
        assertEquals(1, ((List<?>) result.getOutput().get("critiques")).size());
        engine.shutdown();
    }

    @Test
    void stopsAtMaxRounds() {
        ReflectionEngine engine = new ReflectionEngine(
                (goal, draft) -> "还是不行",
                (goal, draft, c) -> draft + "+",
                request -> new LlmClient.ChatResponse("d", List.of(), 0, 0),
                null, 2, 0.2);

        AgentResult result = engine.execute(agent, ctx).join();

        assertEquals(2, result.getOutput().get("rounds"));
        assertEquals("d++", result.getMessage());
        engine.shutdown();
    }
}
