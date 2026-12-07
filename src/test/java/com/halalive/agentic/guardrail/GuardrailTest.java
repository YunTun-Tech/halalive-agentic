package com.halalive.agentic.guardrail;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.react.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 护栏抽象：输入拦截不调用模型、输出改写替换答案、可接 Reflection。
 */
class GuardrailTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

    @Test
    void inputBlockSkipsModelCall() {
        AtomicInteger calls = new AtomicInteger();
        LlmClient llm = request -> {
            calls.incrementAndGet();
            return new LlmClient.ChatResponse("x", List.of(), 1, 1);
        };
        Guardrail blockForbidden = (stage, text) -> text.contains("FORBIDDEN")
                ? Guardrail.Decision.block("命中禁用内容") : Guardrail.Decision.pass();

        AgentResult result = new GuardedEngine(
                (a, ctx) -> CompletableFuture.completedFuture(
                        AgentResult.builder().success(true).message("ok").build()),
                blockForbidden, Guardrail.passThrough())
                .execute(agent, AgentContext.builder().input(Map.of("text", "FORBIDDEN 请求")).build()).join();

        assertFalse(result.isSuccess());
        assertTrue(result.getMessage().contains("输入被拦截"));
        assertEquals(0, calls.get(), "被拦截时不应调用模型");
    }

    @Test
    void outputRewriteReplacesAnswer() {
        Guardrail rewrite = (stage, text) -> stage == Guardrail.Stage.OUTPUT && text.contains("保证")
                ? Guardrail.Decision.rewrite("我们无法作出保证", "去掉绝对化承诺")
                : Guardrail.Decision.pass();

        AgentResult result = new GuardedEngine(
                (a, ctx) -> CompletableFuture.completedFuture(
                        AgentResult.builder().success(true).message("保证100%通过").build()),
                Guardrail.passThrough(), rewrite)
                .execute(agent, AgentContext.builder().input(Map.of("text", "问")).build()).join();

        assertEquals("我们无法作出保证", result.getMessage());
    }

    @Test
    void chainStopsAtFirstBlockAndChainsRewrites() {
        GuardrailChain chain = new GuardrailChain(List.of(
                (stage, text) -> text.contains("BLOCK") ? Guardrail.Decision.block("blocked") : Guardrail.Decision.pass(),
                (stage, text) -> Guardrail.Decision.rewrite(text.replace("bad", "good"), "soften")));

        assertEquals(Guardrail.Verdict.BLOCK, chain.check(Guardrail.Stage.INPUT, "BLOCK bad").verdict());
        assertEquals("good", chain.check(Guardrail.Stage.INPUT, "bad").text());
        assertTrue(chain.check(Guardrail.Stage.INPUT, "fine").isPass());
    }

    @Test
    void criticTurnsBlockIntoReviewReason() {
        GuardrailCritic critic = new GuardrailCritic(
                (stage, text) -> text.contains("100%")
                        ? Guardrail.Decision.block("绝对化表述")
                        : Guardrail.Decision.pass(),
                (goal, draft) -> "OK");

        assertTrue(critic.review("g", "保证100%").contains("不合规"));
        assertEquals("OK", critic.review("g", "正常文案"));
    }
}
