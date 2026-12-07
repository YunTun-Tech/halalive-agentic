/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.observe;

import com.halalive.agentic.agent.AgentResult;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 执行指标门面：把一次 agent 运行翻译成标准的几个指标。
 *
 * <p>命名约定（Prometheus 风格）：</p>
 * <pre>
 * agent_run_total{mode,outcome}
 * agent_run_ms{mode}
 * agent_steps{mode}
 * agent_tool_calls{mode}
 * agent_plan_replans{mode}
 * agent_tokens_total{mode}   （prompt + completion）
 * </pre>
 *
 * <p>打点异常一律吞掉——监控不能影响业务。</p>
 *
 * @author devon
 */
public final class ExecutionMetrics {

    private final MetricsSink sink;

    public ExecutionMetrics(MetricsSink sink) {
        this.sink = sink == null ? new InMemoryMetricsSink() : sink;
    }

    public void record(String agentId, String mode, AgentResult result, long elapsedMs, Throwable error) {
        try {
            Map<String, String> tags = new LinkedHashMap<>();
            tags.put("agent", safe(agentId));
            tags.put("mode", safe(mode));
            tags.put("outcome", outcome(result, error));

            sink.count("agent_run_total", tags, 1);
            sink.observe("agent_run_ms", tags, elapsedMs);

            if (result != null && result.getOutput() != null) {
                Object steps = result.getOutput().get("steps");
                if (steps instanceof Number n) {
                    sink.observe("agent_steps", tags, n.doubleValue());
                }
                Object calls = result.getOutput().get("toolCalls");
                if (calls instanceof Number n) {
                    sink.observe("agent_tool_calls", tags, n.doubleValue());
                }
                Object replans = result.getOutput().get("replans");
                if (replans instanceof Number n) {
                    sink.observe("agent_plan_replans", tags, n.doubleValue());
                }
                Object tokens = result.getOutput().get("totalTokens");
                if (tokens instanceof Number n) {
                    sink.count("agent_tokens_total", tags, n.longValue());
                }
            }
        } catch (RuntimeException ignored) {
            // 监控失败不影响执行
        }
    }

    private String outcome(AgentResult result, Throwable error) {
        if (error != null) {
            return "error";
        }
        return result != null && result.isSuccess() ? "success" : "failed";
    }

    private String safe(String v) {
        return v == null || v.isBlank() ? "unknown" : v;
    }
}
