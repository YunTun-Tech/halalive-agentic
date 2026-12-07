package com.halalive.agentic.blueprint;

import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.react.AgentStreamSink;
import com.halalive.agentic.orchestration.react.LlmClient;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 流式接入：BusinessAgent.chatStream 与 SSE 帧转换。
 */
class StreamingBridgeTest {

    private final Session session = Session.builder()
            .extensions(Map.of(SessionMemoryBridge.KEY_SPACE, "cs")).build();

    @Test
    void reactAgentStreamsTokensThenFinish() {
        LlmClient llm = new LlmClient() {
            @Override
            public ChatResponse complete(ChatRequest request) {
                return new ChatResponse("你好", List.of(), 1, 1);
            }

            @Override
            public ChatResponse completeStream(ChatRequest request, StreamListener listener) {
                listener.onDelta("你");
                listener.onDelta("好");
                ChatResponse r = new ChatResponse("你好", List.of(), 2, 2);
                listener.onComplete(r);
                return r;
            }
        };
        AgentBlueprint bp = AgentBlueprint.builder()
                .id("cs").model("m").instructions("i")
                .mode(ExecutionMode.REACT).space("cs").build();

        List<String> tokens = new CopyOnWriteArrayList<>();
        List<String> frames = new CopyOnWriteArrayList<>();
        SseAgentStream sse = new SseAgentStream(frames::add);

        try (BusinessAgent agent = new BusinessAgent(bp, llm)) {
            AgentResult result = agent.chatStream(session, "hi", new AgentStreamSink() {
                @Override
                public void onToken(String delta) {
                    tokens.add(delta);
                    sse.onToken(delta);
                }

                @Override
                public void onFinish(AgentResult r) {
                    sse.onFinish(r);
                }
            }).join();

            assertEquals("你好", result.getMessage());
            assertEquals(List.of("你", "好"), tokens);
            assertTrue(frames.get(0).startsWith("data: {\"type\":\"token\",\"text\":\"你\"}"));
            assertTrue(frames.get(frames.size() - 1).contains("\"type\":\"finish\""));
        }
    }

    @Test
    void nonStreamingModeStillFinishesOnce() {
        // REFLECTION 不实现 StreamingAgentEngine → 退化为整段推送
        LlmClient llm = new LlmClient() {
            @Override
            public ChatResponse complete(ChatRequest request) {
                return new ChatResponse("OK", List.of(), 1, 1);
            }
        };
        AgentBlueprint bp = AgentBlueprint.builder()
                .id("e").model("m").instructions("i")
                .mode(ExecutionMode.REFLECTION).space("cs").build();

        List<String> tokens = new CopyOnWriteArrayList<>();
        List<String> frames = new CopyOnWriteArrayList<>();

        try (BusinessAgent agent = new BusinessAgent(bp, llm)) {
            agent.chatStream(session, "hi", new AgentStreamSink() {
                @Override
                public void onToken(String delta) {
                    tokens.add(delta);
                }

                @Override
                public void onFinish(AgentResult r) {
                    frames.add("finish:" + r.getMessage());
                }
            }).join();

            assertTrue(tokens.size() >= 1, "至少推一次整段");
            assertEquals("finish:OK", frames.get(0));
        }
    }

    @Test
    void sseFramesCarryToolEvents() {
        List<String> frames = new CopyOnWriteArrayList<>();
        SseAgentStream sse = new SseAgentStream(frames::add);

        sse.onToolCall("order_status", Map.of("orderNo", "A1"));
        sse.onToolResult("order_status", true, "已发货");
        sse.onError(new IllegalStateException("boom"));

        assertTrue(frames.get(0).contains("\"type\":\"tool_call\""));
        assertTrue(frames.get(1).contains("\"success\":true"));
        assertTrue(frames.get(2).contains("\"type\":\"error\""));
        assertTrue(frames.get(2).contains("boom"));
    }
}
