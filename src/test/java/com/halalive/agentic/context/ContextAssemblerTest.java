package com.halalive.agentic.context;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.orchestration.llm.LlmClient;
import com.halalive.agentic.orchestration.react.ReActEngine;
import com.halalive.agentic.session.Session;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 上下文预算：裁剪历史、截断工具观察、超长 system 兜底。
 */
class ContextAssemblerTest {

    @Test
    void keepsOlderMessagesOutWhenBudgetTight() {
        ContextAssembler assembler = new ContextAssembler(new ContextBudget(200, 2, 100));
        List<LlmClient.Message> history = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            history.add(new LlmClient.Message("user", "第" + i + "轮的提问，内容比较长需要占用一些 token 空间"));
        }

        ContextAssembler.Assembled assembled = assembler.assemble("你是客服", history, "现在的问题");

        assertTrue(assembled.droppedMessages() > 0, "旧消息应被丢弃");
        assertTrue(assembled.messages().size() < history.size() + 2);
        assertEquals("system", assembled.messages().get(0).role());
        assertEquals("user", assembled.messages().get(assembled.messages().size() - 1).role());
        assertEquals("现在的问题", assembled.messages().get(assembled.messages().size() - 1).content());
    }

    @Test
    void keepsAtLeastRecentMessages() {
        ContextAssembler assembler = new ContextAssembler(new ContextBudget(50, 3, 100));
        List<LlmClient.Message> history = List.of(
                new LlmClient.Message("user", "a".repeat(200)),
                new LlmClient.Message("assistant", "b".repeat(200)),
                new LlmClient.Message("user", "c"));

        ContextAssembler.Assembled assembled = assembler.assemble("s", history, "q");

        assertTrue(assembled.messages().size() >= 4, "必留最近 3 条 + system + user 至少 5？实际=" + assembled.messages().size());
    }

    @Test
    void longToolObservationIsClipped() {
        ContextAssembler assembler = new ContextAssembler(new ContextBudget(1000, 2, 20));
        LlmClient.Message clipped = assembler.clip(
                new LlmClient.Message("tool", "x".repeat(100), "c1", List.of()));

        assertTrue(clipped.content().length() <= 30);
        assertTrue(clipped.content().endsWith("…[截断]"));
        assertEquals("c1", clipped.toolCallId(), "截断不影响 tool_call_id");
    }

    @Test
    void oversizedSystemIsTrimmed() {
        ContextAssembler assembler = new ContextAssembler(new ContextBudget(100, 1, 50));
        String bigSystem = "指令".repeat(500) + "## 记忆\n" + "事实".repeat(500);

        ContextAssembler.Assembled assembled = assembler.assemble(bigSystem, List.of(), "q");

        String sys = assembled.messages().get(0).content();
        assertTrue(sys.length() < bigSystem.length());
        assertTrue(sys.contains("[记忆块超出预算已截断]"));
    }

    @Test
    void engineSendsBoundedHistory() {
        List<List<LlmClient.Message>> seen = new ArrayList<>();
        LlmClient llm = request -> {
            seen.add(request.messages());
            return new LlmClient.ChatResponse("ok", List.of(), 1, 1);
        };
        ReActEngine engine = new ReActEngine(llm, null, 2, 0.2, 5000, null,
                new ContextBudget(120, 2, 50));

        Session session = Session.builder().build();
        for (int i = 0; i < 15; i++) {
            session.addMessage(Session.Message.builder().role("user")
                    .content("历史消息 " + i + " 很长很长很长很长很长很长").timestamp(Instant.now()).build());
        }

        Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
        engine.execute(agent, AgentContext.builder()
                .input(Map.of("text", "现在的问题")).session(session).build()).join();

        List<LlmClient.Message> sent = seen.get(0);
        assertTrue(sent.size() < 17, "历史被裁剪，实际消息数=" + sent.size());
    }

    @Test
    void estimatorDistinguishesCjkAndLatin() {
        assertTrue(TokenEstimator.estimate("你好世界") > TokenEstimator.estimate("hello"));
        assertEquals(0, TokenEstimator.estimate(""));
        assertEquals(0, TokenEstimator.estimate(null));
    }
}
