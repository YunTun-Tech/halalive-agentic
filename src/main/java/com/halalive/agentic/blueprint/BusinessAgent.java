/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.ToolRegistry;
import com.halalive.agentic.memory.runtime.MemoryModules;
import com.halalive.agentic.memory.runtime.MemoryProfile;
import com.halalive.agentic.observe.ExecutionMetrics;
import com.halalive.agentic.observe.MeteredEngine;
import com.halalive.agentic.observe.MetricsSink;
import com.halalive.agentic.trace.SpanRecorder;
import com.halalive.agentic.trace.TraceRecorder;
import com.halalive.agentic.trace.TraceSampler;
import com.halalive.agentic.trace.TracingEngine;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.StreamingAgentEngine;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.session.Session;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import com.halalive.agentic.protocol.toolcalling.ObservedTool;

/**
 * 组装好的业务智能体：蓝图 + 模型 = 可直接对话。
 *
 * <p>它把三件事粘起来，业务不用关心中间细节：</p>
 * <ol>
 *   <li>记忆：按 space / tenant 建 MemoryModules（含规则种子、outbox、定时落库）</li>
 *   <li>执行：按 mode 由 {@link EngineFactory} 造对应引擎</li>
 *   <li>工具：把蓝图里的工具注册进 ToolRegistry，交给引擎</li>
 * </ol>
 *
 * <pre>
 * BusinessAgent agent = new BusinessAgent(blueprint, llmClient);
 * AgentResult r = agent.chat(session, "客户问 MOQ 是多少");
 * </pre>
 *
 * @author devon
 */
public final class BusinessAgent implements AutoCloseable {

    private final AgentBlueprint blueprint;
    private final ToolRegistry registry;
    private final MemoryModules modules;
    private final Agent agent;
    private final AgentEngine engine;
    private final ExecutionMetrics metrics;

    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm) {
        this(blueprint, llm, null, null, null);
    }

    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm, MemoryModules modules) {
        this(blueprint, llm, modules, null, null);
    }

    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm, MemoryModules modules, MetricsSink sink) {
        this(blueprint, llm, modules, sink, null);
    }

    /**
     * @param modules 复用已有记忆模块；null 则按蓝图新建（内存实现，生产替换）
     * @param sink    指标出口；null 则用内存实现（可在 chat 后读 agent.metrics()）
     * @param tracer  轨迹出口；null 则不记录（生产建议接 JDBC/日志）
     */
    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm, MemoryModules modules,
                         MetricsSink sink, TraceRecorder tracer) {
        this(blueprint, llm, modules, sink, tracer, null, null, null);
    }

    /**
     * @param spanRecorder span 出口；null 则不记录 span（但根 span/事件仍可用 noop 安全运行）
     * @param sampler      采样器；null 则全量采样
     * @param eventBus     生命周期事件总线；null 则不发布事件
     */
    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm, MemoryModules modules,
                         MetricsSink sink, TraceRecorder tracer, SpanRecorder spanRecorder,
                         TraceSampler sampler, com.halalive.agentic.event.AgentEventBus eventBus) {
        this(blueprint, llm, modules, sink, tracer, spanRecorder, sampler, eventBus, null, false);
    }

    public BusinessAgent(AgentBlueprint blueprint, FunctionCallingModel llm, MemoryModules modules,
                         MetricsSink sink, TraceRecorder tracer, SpanRecorder spanRecorder,
                         TraceSampler sampler, com.halalive.agentic.event.AgentEventBus eventBus,
                         com.halalive.agentic.trace.DetailRecorder detailRecorder, boolean detailEnabled) {
        this.blueprint = blueprint;
        this.registry = new DefaultToolRegistry();
        // 工具统一包一层观测装饰器：协议底层日志 + 协议指标（含 MCP 工具，协议归属按定义 metadata 识别）
        blueprint.tools().forEach(t -> registry.register(new ObservedTool(t, sink)));

        this.modules = modules == null
                ? MemoryModules.inMemory(MemoryProfile.of(blueprint.space(), blueprint.tenantId(),
                blueprint.options().promptCharBudget()))
                : modules;

        String agentType = blueprint.id() == null || blueprint.id().isBlank() ? "agent" : blueprint.id();
        this.agent = AgentBuilder.builder()
                .id(com.halalive.agentic.agent.AgentId.of(agentType,
                        java.util.UUID.randomUUID().toString().substring(0, 8)))
                .model(blueprint.model())
                .instructions(blueprint.instructions())
                .toolRegistry(registry)
                .memoryStrategy(new com.halalive.agentic.session.MemorySessionStrategy())
                .build();

        this.metrics = new ExecutionMetrics(sink);
        com.halalive.agentic.orchestration.AgentEngine core = new MeteredEngine(
                EngineFactory.create(blueprint.mode(),
                        llm == null ? null : new com.halalive.agentic.trace.TracingLlmClient(llm, sink),
                        blueprint.model(),
                        this.modules.bridge(), blueprint.options()),
                metrics, blueprint.id(), blueprint.mode().name());
        this.engine = new TracingEngine(core, tracer, blueprint.id(), blueprint.mode().name(),
                spanRecorder == null ? com.halalive.agentic.trace.SpanRecorder.noop() : spanRecorder,
                sampler == null ? com.halalive.agentic.trace.TraceSampler.always() : sampler,
                eventBus, detailRecorder, detailEnabled);
    }

    /** 同步对话（内部仍是异步引擎，这里只是 join）。 */
    public AgentResult chat(Session session, String text) {
        return chatAsync(session, text).join();
    }

    public CompletableFuture<AgentResult> chatAsync(Session session, String text) {
        return engine.execute(agent, AgentContext.builder()
                .input(Map.of("text", text == null ? "" : text))
                .session(session)
                .toolRegistry(registry)
                .build());
    }

    /**
     * 流式对话：引擎支持流式就逐字推；不支持（Plan/Reflection 等）则整段完成后推一次。
     */
    public CompletableFuture<AgentResult> chatStream(Session session, String text, AgentStreamSink sink) {
        return chatStream(session, text, sink, null);
    }

    /**
     * 流式对话，带扩展上下文（如 bizModule/bizRef 计量归属）。扩展会放进 {@link AgentContext#getExtensions()}，
     * 引擎在工作线程上据此设置计量上下文。
     */
    public CompletableFuture<AgentResult> chatStream(Session session, String text, AgentStreamSink sink,
                                                     Map<String, Object> extensions) {
        AgentContext ctx = AgentContext.builder()
                .input(Map.of("text", text == null ? "" : text))
                .session(session)
                .toolRegistry(registry)
                .extensions(extensions)
                .build();
        if (engine instanceof StreamingAgentEngine streaming) {
            return streaming.executeStream(agent, ctx, sink);
        }
        return engine.execute(agent, ctx).thenApply(result -> {
            if (sink != null) {
                if (result.getMessage() != null && !result.getMessage().isEmpty()) {
                    sink.onToken(result.getMessage());
                }
                sink.onFinish(result);
            }
            return result;
        });
    }

    public AgentBlueprint blueprint() {
        return blueprint;
    }

    public Agent agent() {
        return agent;
    }

    public AgentEngine engine() {
        return engine;
    }

    public ToolRegistry tools() {
        return registry;
    }

    public MemoryModules memory() {
        return modules;
    }

    /** 指标门面：chat 后可直接读 run_ms / steps 等采样。 */
    public ExecutionMetrics metrics() {
        return metrics;
    }

    @Override
    public void close() {
        modules.close();
        AgentEngine target = engine instanceof com.halalive.agentic.trace.TracingEngine tracing
                ? tracing.delegate() : engine;
        if (target instanceof MeteredEngine metered) {
            target = metered.delegate();
        }
        if (target instanceof com.halalive.agentic.orchestration.react.ReActEngine react) {
            react.shutdown();
        } else if (target instanceof com.halalive.agentic.orchestration.toolcall.ToolCallEngine tc) {
            tc.shutdown();
        } else if (target instanceof com.halalive.agentic.orchestration.plan.PlanExecuteEngine plan) {
            plan.shutdown();
        } else if (target instanceof com.halalive.agentic.orchestration.reflection.ReflectionEngine refl) {
            refl.shutdown();
        } else if (target instanceof com.halalive.agentic.orchestration.selfconsistency.SelfConsistencyEngine sc) {
            sc.shutdown();
        }
    }
}
