/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 可观测性：指标打点与执行装饰器。
 *
 * <pre>
 * MetricsSink         出口原语：count / observe / gauge
 * InMemoryMetricsSink 内存实现（测试、本地排查、导出快照）
 * ExecutionMetrics    指标门面：run_total / run_ms / steps / tool_calls / plan_replans
 * MeteredEngine       装饰器：包任意 AgentEngine，自动记录耗时与结果
 * </pre>
 *
 * <p>打点失败一律吞掉；监控是旁路，不参与业务判定。</p>
 */
package com.halalive.agentic.observe;
