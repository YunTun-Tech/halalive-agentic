package com.halalive.agentic.capability;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具治理：结果截断、超时、频率、单次配额。
 */
class ToolGovernanceTest {

    @Test
    void truncatesOversizedResult() {
        ToolGovernor gov = new ToolGovernor(new InMemoryRateLimiter())
                .policy("big", new ToolPolicy(Duration.ofSeconds(5), 20, 0, 0));

        ToolResult r = gov.wrap(tool("big", input -> "x".repeat(100)))
                .execute(input("s1")).join();

        assertTrue(r.isSuccess());
        String data = String.valueOf(r.getData());
        assertTrue(data.endsWith("…[结果超出上限已截断]"));
        assertTrue(data.length() < 60);
    }

    @Test
    void timesOutSlowTool() {
        ToolGovernor gov = new ToolGovernor(new InMemoryRateLimiter())
                .policy("slow", new ToolPolicy(Duration.ofMillis(80), 1000, 0, 0));

        ToolResult r = gov.wrap(tool("slow", input -> {
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "done";
        })).execute(input("s1")).join();

        assertFalse(r.isSuccess());
        assertTrue(r.getErrorMessage().contains("timeout"));
    }

    @Test
    void enforcesRateLimit() {
        InMemoryRateLimiter limiter = new InMemoryRateLimiter();
        ToolGovernor gov = new ToolGovernor(limiter)
                .policy("limited", new ToolPolicy(Duration.ofSeconds(1), 100, 2, 0));
        Tool tool = gov.wrap(tool("limited", input -> "ok"));

        assertTrue(tool.execute(input("s1")).join().isSuccess());
        assertTrue(tool.execute(input("s1")).join().isSuccess());
        ToolResult third = tool.execute(input("s1")).join();
        assertFalse(third.isSuccess());
        assertTrue(third.getErrorMessage().contains("rate limit"));
    }

    @Test
    void enforcesPerRunQuotaPerSession() {
        ToolGovernor gov = new ToolGovernor(new InMemoryRateLimiter())
                .defaultPolicy(ToolPolicy.defaults().withMaxCallsPerRun(1));
        Tool tool = gov.wrap(tool("quota", input -> "ok"));

        assertTrue(tool.execute(input("run-A")).join().isSuccess());
        assertFalse(tool.execute(input("run-A")).join().isSuccess(), "同一运行被限");
        assertTrue(tool.execute(input("run-B")).join().isSuccess(), "不同运行独立计数");
    }

    @Test
    void toolReportedFailurePassesThrough() {
        Tool failing = new Tool() {
            private final ToolDefinition def = ToolDefinition.builder()
                    .name("failing").description("d").inputSchemaJson("{}").build();

            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .success(false).errorMessage("upstream 503").build());
            }
        };
        ToolResult r = new ToolGovernor(new InMemoryRateLimiter()).wrap(failing)
                .execute(input("s1")).join();

        assertFalse(r.isSuccess());
        assertEquals("upstream 503", r.getErrorMessage(), "治理层不改写业务错误");
    }

    private ToolInput input(String sessionId) {
        return ToolInput.builder().invocationId("inv-" + sessionId).sessionId(sessionId)
                .arguments(Map.of()).build();
    }

    private Tool tool(String name, java.util.function.Function<ToolInput, String> body) {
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
                        .data(body.apply(input))
                        .build());
            }
        };
    }
}
