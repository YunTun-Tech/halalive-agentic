package com.halalive.agentic.orchestration.plan;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Plan-and-Execute：按计划执行、失败重规划、上限保护。
 */
class PlanExecuteEngineTest {

    private final Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
    private final AgentContext ctx = AgentContext.builder().input(Map.of("text", "背调这家客户")).build();

    @Test
    void executesPlanInOrder() {
        List<String> seen = new ArrayList<>();
        Planner planner = (goal, obs) -> new Plan(goal, List.of(
                new PlanStep("1", "查工商信息", "公司主体"),
                new PlanStep("2", "查进出口记录", "近一年提单")));
        PlanExecuteEngine.StepRecord[] unused = new PlanExecuteEngine.StepRecord[0];

        StepExecutor executor = (a, c, step, obs) -> {
            seen.add(step.id());
            return CompletableFuture.completedFuture("done-" + step.id());
        };
        PlanExecuteEngine engine = new PlanExecuteEngine(planner, executor);

        AgentResult result = engine.execute(agent, ctx).join();

        assertTrue(result.isSuccess());
        assertEquals(List.of("1", "2"), seen);
        assertEquals("done-2", result.getOutput().get("answer"));
        assertEquals(2, result.getOutput().get("executed"));
        assertEquals(0, result.getOutput().get("replans"));
        engine.shutdown();
    }

    @Test
    void replansAfterFailureWithObservations() {
        AtomicInteger planCalls = new AtomicInteger();
        List<List<String>> seenObservations = new ArrayList<>();

        Planner planner = (goal, obs) -> {
            seenObservations.add(List.copyOf(obs));
            return planCalls.incrementAndGet() == 1
                    ? new Plan(goal, List.of(new PlanStep("1", "走不通的路")))
                    : new Plan(goal, List.of(new PlanStep("2", "换一条路")));
        };

        AtomicInteger executions = new AtomicInteger();
        StepExecutor executor = (a, c, step, obs) -> {
            if (executions.incrementAndGet() == 1) {
                return CompletableFuture.failedFuture(new IllegalStateException("接口 403"));
            }
            return CompletableFuture.completedFuture("成功：" + step.description());
        };

        PlanExecuteEngine engine = new PlanExecuteEngine(planner, executor, null, 12, 2);
        AgentResult result = engine.execute(agent, ctx).join();

        assertTrue(result.isSuccess());
        assertEquals(1, result.getOutput().get("replans"));
        assertEquals(1, seenObservations.size() - 1, "第二次规划带着失败观察");
        assertTrue(seenObservations.get(1).stream().anyMatch(o -> o.contains("接口 403")));
        assertTrue(String.valueOf(result.getOutput().get("answer")).contains("换一条路"));
        engine.shutdown();
    }

    @Test
    void givesUpWhenReplansExhausted() {
        Planner planner = (goal, obs) -> new Plan(goal, List.of(new PlanStep("1", "总是失败")));
        StepExecutor executor = (a, c, step, obs) -> CompletableFuture.failedFuture(new IllegalStateException("down"));

        PlanExecuteEngine engine = new PlanExecuteEngine(planner, executor, null, 12, 1);
        AgentResult result = engine.execute(agent, ctx).join();

        assertTrue(!result.isSuccess());
        assertTrue(result.getMessage().contains("重规划次数用尽"));
        engine.shutdown();
    }

    @Test
    void respectsStepLimit() {
        Planner planner = (goal, obs) -> new Plan(goal, List.of(
                new PlanStep("1", "a"), new PlanStep("2", "b"), new PlanStep("3", "c")));
        AtomicInteger runs = new AtomicInteger();
        StepExecutor executor = (a, c, step, obs) -> {
            runs.incrementAndGet();
            return CompletableFuture.completedFuture("ok");
        };

        PlanExecuteEngine engine = new PlanExecuteEngine(planner, executor, null, 2, 0);
        AgentResult result = engine.execute(agent, ctx).join();

        assertTrue(result.isSuccess());
        assertEquals(2, runs.get(), "步骤上限 2");
        engine.shutdown();
    }
}
