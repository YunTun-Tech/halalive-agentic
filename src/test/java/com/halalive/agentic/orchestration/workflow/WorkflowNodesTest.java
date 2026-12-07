package com.halalive.agentic.orchestration.workflow;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.orchestration.react.LlmClient;
import com.halalive.agentic.orchestration.react.ReActEngine;
import com.halalive.agentic.orchestration.workflow.nodes.AgentNode;
import com.halalive.agentic.orchestration.workflow.nodes.ToolNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流节点：智能体节点、工具节点、条件跳过。
 */
class WorkflowNodesTest {

    private final WorkflowEngine engine = new WorkflowEngine();

    @Test
    void agentNodeFeedsToolNode() {
        AtomicReference<Map<String, Object>> savedArgs = new AtomicReference<>();
        List<String> order = new CopyOnWriteArrayList<>();

        Tool save = tool("save_quote", args -> {
            savedArgs.set(args);
            order.add("save_quote");
            return "quote-123";
        });

        LlmClient llm = request -> new LlmClient.ChatResponse("报价草稿：每箱 2.35 美元", List.of(), 0, 0);
        ReActEngine react = new ReActEngine(llm);
        Agent writer = AgentBuilder.builder().model("m").instructions("你是报价员").build();

        List<WorkflowNode> nodes = List.of(
                AgentNode.of("draft", Set.of(), writer, react, st -> "给迪拜客户报价"),
                ToolNode.of("save", Set.of("draft"), save,
                        st -> Map.of("quote", String.valueOf(st.get("draft")))));

        WorkflowEngine.WorkflowResult result = engine.run(
                new WorkflowDefinition("quote", nodes), Map.of("text", "报价")).join();

        assertTrue(result.success());
        assertEquals("报价草稿：每箱 2.35 美元", result.results().get("draft"));
        assertEquals("quote-123", result.results().get("save"));
        assertEquals("报价草稿：每箱 2.35 美元", savedArgs.get().get("quote"));
        react.shutdown();
    }

    @Test
    void conditionalNodeIsSkippedWithoutFailing() {
        WorkflowNode check = WorkflowNode.of("check", Set.of(), st ->
                CompletableFuture.completedFuture("no"));
        WorkflowNode expensive = WorkflowNode.conditional("expensive", Set.of("check"),
                st -> "yes".equals(st.get("check")),
                st -> CompletableFuture.completedFuture("ran"));

        WorkflowEngine.WorkflowResult result = engine.run(
                new WorkflowDefinition("branch", List.of(check, expensive)), Map.of()).join();

        assertTrue(result.success(), "跳过不是失败");
        assertSame(WorkflowState.SKIP, result.results().get("expensive"));
        assertTrue(result.errors().isEmpty());
    }

    @Test
    void skipPropagatesToDownstreamConditions() {
        WorkflowNode check = WorkflowNode.of("check", Set.of(), st ->
                CompletableFuture.completedFuture("no"));
        WorkflowNode expensive = WorkflowNode.conditional("expensive", Set.of("check"),
                st -> "yes".equals(st.get("check")),
                st -> CompletableFuture.completedFuture("ran"));
        WorkflowNode report = WorkflowNode.conditional("report", Set.of("expensive"),
                st -> !st.isSkipped("expensive"),
                st -> CompletableFuture.completedFuture("reported"));

        WorkflowEngine.WorkflowResult result = engine.run(
                new WorkflowDefinition("chain", List.of(check, expensive, report)), Map.of()).join();

        assertTrue(result.success());
        assertSame(WorkflowState.SKIP, result.results().get("report"), "上游被跳过，下游也跳过");
    }

    private Tool tool(String name, java.util.function.Function<Map<String, Object>, String> body) {
        return new Tool() {
            private final ToolDefinition def = ToolDefinition.builder()
                    .name(name).description(name).inputSchemaJson("{}").build();

            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .invocationId(input.getInvocationId())
                        .success(true)
                        .data(body.apply(input.getArguments()))
                        .build());
            }
        };
    }
}
