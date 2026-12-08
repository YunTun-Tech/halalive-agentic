package com.halalive.agentic.orchestration.react;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.llm.LlmClient;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.runtime.DefaultMemoryGate;
import com.halalive.agentic.memory.runtime.DefaultMemoryManager;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ReAct 循环：调工具 → 观察 → 收敛；步数上限；记忆注入与回写。
 */
class ReActEngineTest {

    private final AtomicInteger toolCalls = new AtomicInteger();

    @Test
    void toolCallThenFinalAnswer() {
        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "echo", Map.of("text", "hello"))), 0, 0),
                new LlmClient.ChatResponse("回显：hello", List.of(), 0, 0));

        ReActEngine engine = new ReActEngine(llm);
        Agent agent = AgentBuilder.builder().model("test-model").instructions("你是助手").build();
        AgentContext ctx = AgentContext.builder()
                .input(Map.of("text", "请回显 hello"))
                .toolRegistry(registry())
                .build();

        AgentResult result = engine.execute(agent, ctx).join();

        assertTrue(result.isSuccess());
        assertEquals("回显：hello", result.getOutput().get("answer"));
        assertEquals(2, result.getOutput().get("steps"));
        assertEquals(1, result.getToolCalls().size());
        assertEquals(1, toolCalls.get());
        engine.shutdown();
    }

    @Test
    void llmFailurePropagates() {
        LlmClient boom = request -> {
            throw new IllegalStateException("boom");
        };
        ReActEngine engine = new ReActEngine(boom);
        Agent agent = AgentBuilder.builder().model("m").instructions("i").build();

        RuntimeException e = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> engine.execute(agent, AgentContext.builder()
                        .input(Map.of("text", "hi")).toolRegistry(registry()).build()).join());
        assertTrue(String.valueOf(e.getCause() == null ? e.getMessage() : e.getCause().getMessage())
                .contains("boom"), "异常必须原样抛给上层，不能被吞成\"最大步数\"");
        engine.shutdown();
    }

    @Test
    void stopsAtMaxStepsInsteadOfLoopingForever() {
        LlmClient alwaysTool = request -> new LlmClient.ChatResponse("", List.of(
                new LlmClient.ToolCall("c", "echo", Map.of("text", "x"))), 0, 0);
        ReActEngine engine = new ReActEngine(alwaysTool, null, 3, 0.2, 5000);

        Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
        AgentResult result = engine.execute(agent, AgentContext.builder()
                .input(Map.of("text", "loop")).toolRegistry(registry()).build()).join();

        assertTrue(result.isSuccess(), "不崩，只是没收敛");
        assertTrue(result.getMessage().contains("最大步数"));
        assertEquals(3, toolCalls.get());
        engine.shutdown();
    }

    @Test
    void accumulatesTokensAcrossSteps() {
        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "echo", Map.of("text", "a"))), 10, 5),
                new LlmClient.ChatResponse("完成", List.of(), 20, 7));

        ReActEngine engine = new ReActEngine(llm);
        AgentResult result = engine.execute(
                AgentBuilder.builder().model("m").instructions("i").build(),
                AgentContext.builder().input(Map.of("text", "x")).toolRegistry(registry()).build()).join();

        assertEquals(30, result.getOutput().get("promptTokens"));
        assertEquals(12, result.getOutput().get("completionTokens"));
        assertEquals(42, result.getOutput().get("totalTokens"));
        engine.shutdown();
    }

    @Test
    void unknownToolBecomesObservationNotException() {
        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "missing_tool", Map.of())), 0, 0),
                new LlmClient.ChatResponse("我换个方法", List.of(), 0, 0));

        ReActEngine engine = new ReActEngine(llm);
        AgentResult result = engine.execute(
                AgentBuilder.builder().model("m").instructions("i").build(),
                AgentContext.builder().input(Map.of("text", "x")).toolRegistry(registry()).build()).join();

        assertTrue(result.isSuccess());
        assertFalse(result.getToolCalls().get(0).isSuccess());
        assertTrue(result.getToolCalls().get(0).getErrorMessage().contains("tool not found"));
        engine.shutdown();
    }

    @Test
    void memoryIsInjectedBeforeLoopAndWrittenAfter() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        DefaultMemoryManager manager = new DefaultMemoryManager(
                store, new InMemoryMemoryCache(), new DefaultMemoryGate());
        SessionMemoryBridge bridge = new SessionMemoryBridge(manager, new RuleExperienceExtractor(), 1200);

        Session session = Session.builder()
                .extensions(Map.of(SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42",
                        SessionMemoryBridge.KEY_SPACE, "cs"))
                .build();

        ScriptedLlm llm = new ScriptedLlm(
                new LlmClient.ChatResponse("好的，已记录", List.of(), 0, 0),
                new LlmClient.ChatResponse("明白了", List.of(), 0, 0));

        ReActEngine engine = new ReActEngine(llm, bridge, 4, 0.2, 5000);
        Agent agent = AgentBuilder.builder().model("m").instructions("你是客服").build();

        // 第一轮：用户说出禁忌 → 循环后写回会话并抽取
        engine.execute(agent, AgentContext.builder()
                .session(session).input(Map.of("text", "我们不吃猪肉")).build()).join();
        assertEquals(2, session.getHistory().size(), "user + assistant 都写回会话");
        // outbox 是异步的；这里模拟会话结束刷库，保证下一轮可见
        bridge.onSessionEnd(session);
        assertEquals(1, store.size(), "禁忌已落库");

        // 第二轮：提示词里应带上上一轮抽出的记忆
        engine.execute(agent, AgentContext.builder()
                .session(session).input(Map.of("text", "有什么推荐")).build()).join();

        String system = llm.lastSystemPrompt();
        assertTrue(system.contains("你是客服"));
        assertTrue(system.contains("不吃猪肉"), "记忆块进入 system prompt");
        engine.shutdown();
    }


    @Test
    void streamingEmitsTokensToolsAndFinish() {
        List<String> tokens = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<String> tools = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicReference<AgentResult> finished =
                new java.util.concurrent.atomic.AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();

        LlmClient llm = new LlmClient() {
            @Override
            public ChatResponse complete(ChatRequest request) {
                return new ChatResponse("最终", List.of(), 1, 1);
            }

            @Override
            public ChatResponse completeStream(ChatRequest request, StreamListener listener) {
                int n = calls.incrementAndGet();
                if (n == 1) {
                    listener.onDelta("先查");
                    ChatResponse withTool = new ChatResponse("", List.of(
                            new LlmClient.ToolCall("c1", "echo", Map.of("text", "x"))), 3, 2);
                    listener.onComplete(withTool);
                    return withTool;
                }
                listener.onDelta("最终");
                ChatResponse done = new ChatResponse("最终", List.of(), 1, 1);
                listener.onComplete(done);
                return done;
            }
        };

        ReActEngine engine = new ReActEngine(llm);
        engine.executeStream(AgentBuilder.builder().model("m").instructions("i").build(),
                AgentContext.builder().input(Map.of("text", "x")).toolRegistry(registry()).build(),
                new AgentStreamSink() {
                    @Override
                    public void onToken(String delta) {
                        tokens.add(delta);
                    }

                    @Override
                    public void onToolCall(String name, Map<String, Object> arguments) {
                        tools.add(name);
                    }

                    @Override
                    public void onFinish(AgentResult result) {
                        finished.set(result);
                    }
                }).join();

        assertEquals(List.of("先查", "最终"), tokens);
        assertEquals(List.of("echo"), tools);
        assertEquals("最终", finished.get().getMessage());
        engine.shutdown();
    }

    private DefaultToolRegistry registry() {
        DefaultToolRegistry registry = new DefaultToolRegistry();
        registry.register(new Tool() {
            private final ToolDefinition def = ToolDefinition.builder()
                    .name("echo").description("echo back").inputSchemaJson("{}").build();

            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                toolCalls.incrementAndGet();
                Object text = input.getArguments().get("text");
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .invocationId(input.getInvocationId())
                        .success(true)
                        .data(text)
                        .build());
            }
        });
        return registry;
    }

    /** 脚本化模型：按顺序返回预置响应，并记录最后一次 system prompt。 */
    private static final class ScriptedLlm implements LlmClient {
        private final Deque<ChatResponse> script = new ArrayDeque<>();
        private volatile String lastSystem;

        ScriptedLlm(ChatResponse... responses) {
            script.addAll(List.of(responses));
        }

        @Override
        public ChatResponse complete(ChatRequest request) {
            lastSystem = request.messages().stream()
                    .filter(m -> "system".equals(m.role()))
                    .map(Message::content)
                    .findFirst().orElse("");
            ChatResponse next = script.poll();
            if (next == null) {
                return new ChatResponse("", List.of(), 0, 0);
            }
            return next;
        }

        String lastSystemPrompt() {
            return lastSystem == null ? "" : lastSystem;
        }
    }
}
