/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.capability;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 受治理的工具：调用前查频率与配额，调用中限时，调用后截断结果。
 *
 * <p>失败都用 {@link ToolResult#getErrorMessage()} 表达，不抛异常——
 * 引擎把错误当观察结果回灌给模型，让它自己改道。</p>
 *
 * @author devon
 */
final class GovernedTool implements Tool {

    /** 工具真实执行放在独立线程：同步阻塞的工具才可能被超时打断。 */
    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "tool-guard-" + System.nanoTime() % 1000);
        t.setDaemon(true);
        return t;
    });

    private final Tool delegate;
    private final ToolGovernor governor;
    private final RateLimiter limiter;

    GovernedTool(Tool delegate, ToolGovernor governor, RateLimiter limiter) {
        this.delegate = delegate;
        this.governor = governor;
        this.limiter = limiter;
    }

    @Override
    public ToolDefinition getDefinition() {
        return delegate.getDefinition();
    }

    @Override
    public ToolEligibility getEligibility() {
        return delegate.getEligibility();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        String name = getResolvedDefinition().getName();
        ToolPolicy policy = governor.policyFor(name);

        String rateKey = name;
        if (!limiter.tryAcquire(rateKey, policy.rateLimitPerMinute())) {
            return CompletableFuture.completedFuture(fail(input, "rate limit exceeded: " + name));
        }
        String runId = input == null || input.getSessionId() == null ? "default" : input.getSessionId();
        if (!governor.tryConsumeRunQuota(runId, name, policy.maxCallsPerRun())) {
            return CompletableFuture.completedFuture(fail(input, "per-run quota exceeded: " + name));
        }

        return CompletableFuture.supplyAsync(() -> delegate.execute(input), POOL)
                .thenCompose(f -> f)
                .orTimeout(policy.timeout().toMillis(), TimeUnit.MILLISECONDS)
                .handle((result, error) -> {
                    if (error != null) {
                        String reason = error instanceof TimeoutException
                                ? "timeout after " + policy.timeout().toMillis() + "ms: " + name
                                : String.valueOf(error.getMessage());
                        return fail(input, reason);
                    }
                    return truncate(input, result, policy.maxResultChars());
                });
    }

    private ToolResult truncate(ToolInput input, ToolResult result, int maxChars) {
        if (result == null || result.getData() == null || !(result.getData() instanceof String s)
                || s.length() <= maxChars) {
            return result;
        }
        return ToolResult.builder()
                .invocationId(result.getInvocationId() != null ? result.getInvocationId() : input.getInvocationId())
                .success(result.isSuccess())
                .data(s.substring(0, maxChars) + "…[结果超出上限已截断]")
                .errorMessage(result.getErrorMessage())
                .durationMs(result.getDurationMs())
                .build();
    }

    private ToolResult fail(ToolInput input, String message) {
        return ToolResult.builder()
                .invocationId(input == null ? null : input.getInvocationId())
                .success(false)
                .errorMessage(message)
                .build();
    }
}
