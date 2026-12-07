package com.halalive.agentic.approval;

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
import com.halalive.agentic.orchestration.react.ReActEngine;
import com.halalive.agentic.orchestration.workflow.WorkflowDefinition;
import com.halalive.agentic.orchestration.workflow.WorkflowEngine;
import com.halalive.agentic.orchestration.workflow.WorkflowNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审批抽象：工具级（ReAct）与工作流节点级都只依赖 ApprovalGate。
 */
class ApprovalTest {

    private final AtomicInteger invoked = new AtomicInteger();

    @Test
    void rejectedApprovalBlocksToolExecution() {
        ReActEngine engine = new ReActEngine(llmOnce(), null, 4, 0.2, 5000, ApprovalGate.denyAll());
        AgentResult result = engine.execute(agent(), ctx()).join();

        assertEquals(0, invoked.get(), "未批准不得执行工具");
        assertFalse(result.getToolCalls().get(0).isSuccess());
        assertTrue(result.getToolCalls().get(0).getErrorMessage().contains("approval REJECTED"));
        engine.shutdown();
    }

    @Test
    void approvedToolExecutes() {
        ReActEngine engine = new ReActEngine(llmOnce(), null, 4, 0.2, 5000, ApprovalGate.autoApprove());
        AgentResult result = engine.execute(agent(), ctx()).join();

        assertEquals(1, invoked.get());
        assertTrue(result.getToolCalls().get(0).isSuccess());
        engine.shutdown();
    }

    @Test
    void noGateMeansDenyByDefault() {
        ReActEngine engine = new ReActEngine(llmOnce());
        engine.execute(agent(), ctx()).join();
        assertEquals(0, invoked.get(), "没配闸门时默认拒绝，避免误放行");
        engine.shutdown();
    }

    @Test
    void queueHoldsUntilApproved() {
        InMemoryApprovalQueue queue = new InMemoryApprovalQueue();
        CompletableFuture<ApprovalDecision> future = queue.request(
                ApprovalRequest.of("cs-agent", "send_email", Map.of("body", "hi"), "对外发送"));

        assertTrue(future.isDone() == false);
        assertEquals(1, queue.size());
        assertTrue(queue.approve(queue.pending().get(0).request().id()));
        assertEquals(ApprovalDecision.APPROVED, future.join());
        assertEquals(0, queue.size(), "完成后出队");
    }

    @Test
    void workflowApprovalNodeGatesDelegate() {
        WorkflowNode delegate = WorkflowNode.of("send", Set.of(), st ->
                CompletableFuture.completedFuture("sent"));

        InMemoryApprovalQueue queue = new InMemoryApprovalQueue();
        WorkflowNode node = ApprovalNode.of("send", Set.of(), queue,
                st -> ApprovalRequest.of("cs", "send", Map.of(), "需确认"), delegate);

        CompletableFuture<WorkflowEngine.WorkflowResult> running =
                new WorkflowEngine().run(new WorkflowDefinition("wf", List.of(node)), Map.of());
        assertFalse(running.isDone(), "等待审批");

        queue.approve(queue.pending().get(0).request().id());
        WorkflowEngine.WorkflowResult result = running.join();
        assertTrue(result.success());
        assertEquals("sent", result.results().get("send"));
    }

    @Test
    void rejectedWorkflowApprovalFailsNode() {
        WorkflowNode delegate = WorkflowNode.of("send", Set.of(), st ->
                CompletableFuture.completedFuture("sent"));
        WorkflowNode node = ApprovalNode.of("send", Set.of(), ApprovalGate.denyAll(),
                st -> ApprovalRequest.of("cs", "send", Map.of(), "需确认"), delegate);

        WorkflowEngine.WorkflowResult result = new WorkflowEngine()
                .run(new WorkflowDefinition("wf", List.of(node)), Map.of()).join();

        assertFalse(result.success());
        assertTrue(result.errors().get("send").contains("审批未通过"));
    }

    private Agent agent() {
        return AgentBuilder.builder().model("m").instructions("i").build();
    }

    private AgentContext ctx() {
        DefaultToolRegistry registry = new DefaultToolRegistry();
        registry.register(new Tool() {
            private final ToolDefinition def = ToolDefinition.builder()
                    .name("send_email").description("发邮件").inputSchemaJson("{}")
                    .requiresApproval(true).build();

            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                invoked.incrementAndGet();
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .invocationId(input.getInvocationId()).success(true).data("sent").build());
            }
        });
        return AgentContext.builder().input(Map.of("text", "发报价")).toolRegistry(registry).build();
    }

    private LlmClient llmOnce() {
        AtomicInteger calls = new AtomicInteger();
        return request -> {
            if (calls.incrementAndGet() == 1) {
                return new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "send_email", Map.of("to", "buyer"))), 5, 3);
            }
            return new LlmClient.ChatResponse("已处理", List.of(), 2, 2);
        };
    }
}
