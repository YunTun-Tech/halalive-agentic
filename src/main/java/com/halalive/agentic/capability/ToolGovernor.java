/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.capability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 工具治理：按策略包装工具，统一处理超时、结果截断、频率、单次运行配额。
 *
 * <pre>
 * ToolGovernor gov = new ToolGovernor(new InMemoryRateLimiter())
 *         .defaultPolicy(ToolPolicy.defaults())
 *         .policy("send_email", ToolPolicy.fast().withMaxCallsPerRun(3));
 *
 * Tool safe = gov.wrap(rawTool);
 * registry.register(safe);
 * </pre>
 *
 * <p>业务只声明策略，不在每个工具里重复写 if。</p>
 *
 * @author devon
 */
public final class ToolGovernor {

    private final RateLimiter limiter;
    private final Map<String, ToolPolicy> policies = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> runCounters = new ConcurrentHashMap<>();
    private volatile ToolPolicy defaultPolicy = ToolPolicy.defaults();

    public ToolGovernor(RateLimiter limiter) {
        this.limiter = limiter == null ? new InMemoryRateLimiter() : limiter;
    }

    public ToolGovernor defaultPolicy(ToolPolicy policy) {
        if (policy != null) {
            this.defaultPolicy = policy;
        }
        return this;
    }

    public ToolGovernor policy(String toolName, ToolPolicy policy) {
        if (toolName != null && policy != null) {
            policies.put(toolName, policy);
        }
        return this;
    }

    public ToolPolicy policyFor(String toolName) {
        return policies.getOrDefault(toolName, defaultPolicy);
    }

    /** 包装成受治理的工具。 */
    public Tool wrap(Tool delegate) {
        return new GovernedTool(delegate, this, limiter);
    }

    /** 单次运行配额：key = runId|toolName。 */
    boolean tryConsumeRunQuota(String runId, String toolName, int maxCallsPerRun) {
        if (maxCallsPerRun <= 0) {
            return true;
        }
        AtomicInteger counter = runCounters.computeIfAbsent(runId + "|" + toolName, k -> new AtomicInteger());
        return counter.incrementAndGet() <= maxCallsPerRun;
    }

    /** 运行结束清理配额计数，避免 map 泄漏。 */
    public void clearRun(String runId) {
        runCounters.keySet().removeIf(k -> k.startsWith(runId + "|"));
    }

    public Map<String, ToolPolicy> policies() {
        return new LinkedHashMap<>(policies);
    }

    public int activeRuns() {
        return (int) runCounters.keySet().stream().map(k -> k.substring(0, k.indexOf('|'))).distinct().count();
    }
}
