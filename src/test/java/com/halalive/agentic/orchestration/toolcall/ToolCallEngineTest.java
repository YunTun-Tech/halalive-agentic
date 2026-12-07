package com.halalive.agentic.orchestration.toolcall;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.orchestration.react.LlmClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Function Calling：一轮工具调用 + 一次收口；不进入 ReAct 循环。
 */
class ToolCallEngineTest {

    private final AtomicInteger invoked = new AtomicInteger();

    @Test
    void oneToolRoundThenAnswer() {
        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "order_status", Map.of("orderNo", "A1"))), 0, 0),
                new LlmClient.ChatResponse("订单 A1 已发货", List.of(), 0, 0));

        ToolCallEngine engine = new ToolCallEngine(llm);
        AgentResult result = engine.execute(
                AgentBuilder.builder().model("m").instructions("你是订单客服").build(),
                AgentContext.builder().input(Map.of("text", "A1 到哪了")).toolRegistry(registry()).build()).join();

        assertTrue(result.isSuccess());
        assertEquals("订单 A1 已发货", result.getOutput().get("answer"));
        assertEquals(1, result.getOutput().get("toolCalls"));
        assertEquals(2, result.getOutput().get("rounds"));
        assertEquals(1, invoked.get());
        engine.shutdown();
    }

    @Test
    void answersWithoutToolsWhenModelDoesNotCall() {
        ScriptedLlm llm = new ScriptedLlm(new LlmClient.ChatResponse("你好，请问订单号？", List.of(), 0, 0));

        ToolCallEngine engine = new ToolCallEngine(llm);
        AgentResult result = engine.execute(
                AgentBuilder.builder().model("m").instructions("i").build(),
                AgentContext.builder().input(Map.of("text", "查订单")).toolRegistry(registry()).build()).join();

        assertEquals("你好，请问订单号？", result.getMessage());
        assertEquals(0, result.getOutput().get("toolCalls"));
        engine.shutdown();
    }

    @Test
    void unknownToolIsReportedNotThrown() {
        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "nope", Map.of())), 0, 0),
                new LlmClient.ChatResponse("抱歉，查不到", List.of(), 0, 0));

        ToolCallEngine engine = new ToolCallEngine(llm);
        AgentResult result = engine.execute(
                AgentBuilder.builder().model("m").instructions("i").build(),
                AgentContext.builder().input(Map.of("text", "x")).toolRegistry(registry()).build()).join();

        assertTrue(result.isSuccess());
        assertTrue(!result.getToolCalls().get(0).isSuccess());
        engine.shutdown();
    }

    private DefaultToolRegistry registry() {
        DefaultToolRegistry registry = new DefaultToolRegistry();
        registry.register(new Tool() {
            private final ToolDefinition def = ToolDefinition.builder()
                    .name("order_status").description("查订单状态").inputSchemaJson("{}").build();

            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                invoked.incrementAndGet();
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .invocationId(input.getInvocationId()).success(true).data("已发货").build());
            }
        });
        return registry;
    }

    private static final class ScriptedLlm implements LlmClient {
        private final Deque<ChatResponse> script = new ArrayDeque<>();

        ScriptedLlm(ChatResponse... responses) {
            script.addAll(List.of(responses));
        }

        @Override
        public ChatResponse complete(ChatRequest request) {
            ChatResponse next = script.poll();
            return next == null ? new ChatResponse("", List.of(), 0, 0) : next;
        }
    }
}
