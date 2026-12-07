package com.halalive.agentic.blueprint;

import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.observe.InMemoryMetricsSink;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.plan.PlanExecuteEngine;
import com.halalive.agentic.orchestration.react.LlmClient;
import com.halalive.agentic.orchestration.react.ReActEngine;
import com.halalive.agentic.orchestration.reflection.ReflectionEngine;
import com.halalive.agentic.orchestration.selfconsistency.SelfConsistencyEngine;
import com.halalive.agentic.orchestration.toolcall.ToolCallEngine;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抽象接入：一个枚举选模式，蓝图/子类描述业务，框架负责装配。
 */
class BlueprintTest {

    @Test
    void factoryBuildsEnginePerMode() {
        LlmClient llm = request -> new LlmClient.ChatResponse("ok", List.of(), 0, 0);
        ModeOptions o = ModeOptions.defaults();

        assertInstanceOf(ReActEngine.class, EngineFactory.create(ExecutionMode.REACT, llm, "m", null, o));
        assertInstanceOf(ToolCallEngine.class, EngineFactory.create(ExecutionMode.TOOL_CALLING, llm, "m", null, o));
        assertInstanceOf(PlanExecuteEngine.class, EngineFactory.create(ExecutionMode.PLAN_EXECUTE, llm, "m", null, o));
        assertInstanceOf(ReflectionEngine.class, EngineFactory.create(ExecutionMode.REFLECTION, llm, "m", null, o));
        assertInstanceOf(SelfConsistencyEngine.class, EngineFactory.create(ExecutionMode.SELF_CONSISTENCY, llm, "m", null, o));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> EngineFactory.create(ExecutionMode.WORKFLOW, llm, "m", null, o));
        assertTrue(e.getMessage().contains("WorkflowDefinition"));
    }

    @Test
    void blueprintBuildsChatCapableAgentWithMemory() {
        LlmClient llm = request -> new LlmClient.ChatResponse("您好，MOQ 是 5000 件", List.of(), 0, 0);
        AgentBlueprint blueprint = AgentBlueprint.builder()
                .id("cs-agent").model("qwen").instructions("你是 HalaLive 客服")
                .mode(ExecutionMode.REACT).space("cs").tenantId(1)
                .build();

        try (BusinessAgent agent = new BusinessAgent(blueprint, llm)) {
            Session session = Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42",
                            SessionMemoryBridge.KEY_SPACE, "cs"))
                    .build();

            AgentResult result = agent.chat(session, "客户问 MOQ 是多少");

            assertTrue(result.isSuccess());
            assertEquals("您好，MOQ 是 5000 件", result.getMessage());
            assertEquals(2, session.getHistory().size(), "会话历史写回");
            assertTrue(agent.memory().manager().search("cs", null, 100).size() >= 1,
                    "系统词表已作为 GLOBAL 记忆种下");
        }
    }

    @Test
    void inheritanceStyleAgentNeedsOnlyBusinessFacts() {
        LlmClient llm = request -> new LlmClient.ChatResponse("已登记", List.of(), 0, 0);

        class TradeAgent extends AbstractBusinessAgent {
            TradeAgent(LlmClient client) {
                super(client);
            }

            @Override
            protected String id() {
                return "trade-agent";
            }

            @Override
            protected String instructions() {
                return "你是外贸报价助手";
            }

            @Override
            protected ExecutionMode mode() {
                return ExecutionMode.TOOL_CALLING;
            }

            @Override
            protected String space() {
                return "trade";
            }
        }

        try (TradeAgent agent = new TradeAgent(llm)) {
            AgentResult result = agent.chat("/t:halalive/cust:77", "报个价");

            assertTrue(result.isSuccess());
            assertEquals("已登记", result.getMessage());
            assertEquals("trade", agent.delegate().blueprint().space());
            assertInstanceOf(com.halalive.agentic.observe.MeteredEngine.class, agent.delegate().engine());
            assertInstanceOf(ToolCallEngine.class,
                    ((com.halalive.agentic.observe.MeteredEngine) agent.delegate().engine()).delegate());
        }
    }


    @Test
    void businessAgentRecordsMetricsAutomatically() {
        LlmClient llm = request -> new LlmClient.ChatResponse("好的", List.of(), 0, 0);
        InMemoryMetricsSink sink = new InMemoryMetricsSink();
        AgentBlueprint bp = AgentBlueprint.builder()
                .id("cs-agent").model("m").instructions("i")
                .mode(ExecutionMode.REACT).space("cs").build();

        try (BusinessAgent agent = new BusinessAgent(bp, llm, null, sink)) {
            agent.chat(Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SPACE, "cs")).build(), "你好");

            assertEquals(1, sink.counter("agent_run_total",
                    Map.of("agent", "cs-agent", "mode", "REACT", "outcome", "success")));
            assertTrue(sink.samples("agent_run_ms",
                    Map.of("agent", "cs-agent", "mode", "REACT", "outcome", "success")).size() == 1);
        }
    }

    @Test
    void workflowModeRequiresExplicitDefinition() {
        LlmClient llm = request -> new LlmClient.ChatResponse("x", List.of(), 0, 0);
        AgentBlueprint blueprint = AgentBlueprint.builder()
                .mode(ExecutionMode.WORKFLOW).space("cs").build();

        assertThrows(IllegalArgumentException.class, () -> new BusinessAgent(blueprint, llm),
                "通用装配不知道 DAG，应在构造期就报错");
    }

    @Test
    void sameBlueprintGivesSameDefaults() {
        ModeOptions o = ModeOptions.defaults();
        assertEquals(8, o.maxSteps());
        assertEquals(2200, o.promptCharBudget());
        assertEquals(3200, ModeOptions.deep().promptCharBudget());
        assertEquals(3000, o.withPromptBudget(3000).promptCharBudget());
    }

    @SuppressWarnings("unused")
    private static final class Scripted extends ArrayDeque<LlmClient.ChatResponse> {
    }
}
