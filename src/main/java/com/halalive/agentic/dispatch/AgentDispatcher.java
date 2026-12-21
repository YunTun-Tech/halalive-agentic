/*
 * MIT License
 *
 * Copyright (c) 2026 halalive.com
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */


package com.halalive.agentic.dispatch;

import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.blueprint.AgentBlueprint;
import com.halalive.agentic.blueprint.BlueprintRegistry;
import com.halalive.agentic.blueprint.BusinessAgent;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 调度器：按智能体 id 从 {@link BlueprintRegistry} 取蓝图，构建 {@link BusinessAgent} 并执行。
 *
 * <p>未注册的 id 不抛异常，返回失败结果（带上已注册清单），避免定时任务里静默成功。
 * 业务侧只实现 {@link AgentProvider} 声明蓝图，不关心构建与执行细节。</p>
 */
@Slf4j
public class AgentDispatcher {

    private static final String LOG_TAG = "[AGENT-DISPATCH]";

    private final BlueprintRegistry registry;
    private final FunctionCallingModel llm;
    private final com.halalive.agentic.observe.MetricsSink metricsSink;
    private final com.halalive.agentic.trace.TraceRecorder traceRecorder;
    private final com.halalive.agentic.trace.SpanRecorder spanRecorder;
    private final com.halalive.agentic.trace.TraceSampler traceSampler;
    private final com.halalive.agentic.event.AgentEventBus eventBus;
    private final com.halalive.agentic.trace.DetailRecorder detailRecorder;
    private final boolean detailEnabled;
    /** 记忆供给器：null = 沿用 BusinessAgent 的进程内默认实现。 */
    private final MemoryModulesProvider memoryProvider;

    public AgentDispatcher(BlueprintRegistry registry, FunctionCallingModel llm) {
        this(registry, llm, null, null,
                com.halalive.agentic.trace.SpanRecorder.noop(),
                com.halalive.agentic.trace.TraceSampler.always(), null, null, false);
    }

    public AgentDispatcher(BlueprintRegistry registry, FunctionCallingModel llm,
                           com.halalive.agentic.observe.MetricsSink metricsSink,
                           com.halalive.agentic.trace.TraceRecorder traceRecorder,
                           com.halalive.agentic.trace.SpanRecorder spanRecorder,
                           com.halalive.agentic.trace.TraceSampler traceSampler,
                           com.halalive.agentic.event.AgentEventBus eventBus) {
        this(registry, llm, metricsSink, traceRecorder, spanRecorder, traceSampler, eventBus, null, false);
    }

    public AgentDispatcher(BlueprintRegistry registry, FunctionCallingModel llm,
                           com.halalive.agentic.observe.MetricsSink metricsSink,
                           com.halalive.agentic.trace.TraceRecorder traceRecorder,
                           com.halalive.agentic.trace.SpanRecorder spanRecorder,
                           com.halalive.agentic.trace.TraceSampler traceSampler,
                           com.halalive.agentic.event.AgentEventBus eventBus,
                           com.halalive.agentic.trace.DetailRecorder detailRecorder,
                           boolean detailEnabled) {
        this(registry, llm, metricsSink, traceRecorder, spanRecorder, traceSampler, eventBus,
                detailRecorder, detailEnabled, null);
    }

    /**
     * @param memoryProvider 记忆供给器；null = 每次执行创建进程内记忆（旧行为）。
     *                       传入时由 BusinessAgent 负责 close（含 flush 落库）。
     */
    public AgentDispatcher(BlueprintRegistry registry, FunctionCallingModel llm,
                           com.halalive.agentic.observe.MetricsSink metricsSink,
                           com.halalive.agentic.trace.TraceRecorder traceRecorder,
                           com.halalive.agentic.trace.SpanRecorder spanRecorder,
                           com.halalive.agentic.trace.TraceSampler traceSampler,
                           com.halalive.agentic.event.AgentEventBus eventBus,
                           com.halalive.agentic.trace.DetailRecorder detailRecorder,
                           boolean detailEnabled,
                           MemoryModulesProvider memoryProvider) {
        this.registry = registry;
        this.llm = llm;
        this.metricsSink = metricsSink;
        this.traceRecorder = traceRecorder;
        this.spanRecorder = spanRecorder;
        this.traceSampler = traceSampler;
        this.eventBus = eventBus;
        this.detailRecorder = detailRecorder;
        this.detailEnabled = detailEnabled;
        this.memoryProvider = memoryProvider;
    }

    /** 是否已注册该智能体。 */
    public boolean isRegistered(String agentType) {
        return registry.find(agentType).isPresent();
    }

    public Optional<AgentBlueprint> resolve(String agentType) {
        return registry.find(agentType);
    }

    /** 构建可运行的智能体；类型未注册时返回 {@code null}。 */
    public BusinessAgent build(String agentType) {
        Optional<AgentBlueprint> blueprint = registry.find(agentType);
        if (blueprint.isEmpty()) {
            log.warn(LOG_TAG + " Unregistered agentType='{}'. Registered: {}", agentType, registeredTypes());
            return null;
        }
        com.halalive.agentic.memory.runtime.MemoryModules modules = null;
        if (memoryProvider != null) {
            try {
                modules = memoryProvider.modulesFor(blueprint.get());
            } catch (RuntimeException e) {
                log.warn(LOG_TAG + " memory provider failed for '{}', fallback to in-memory: {}",
                        agentType, e.getMessage());
            }
        }
        return new BusinessAgent(blueprint.get(), llm, modules, metricsSink, traceRecorder,
                spanRecorder, traceSampler, eventBus, detailRecorder, detailEnabled);
    }

    /** 执行一次；input 作为这次任务的入参。 */
    public AgentResult execute(String agentType, String taskId, Map<String, Object> input) {
        return execute(agentType, taskId, input, null);
    }

    /** 带扩展上下文的执行（取消标记、渠道等由调用方塞 extensions）。 */
    public AgentResult execute(String agentType, String taskId, Map<String, Object> input,
                               Map<String, Object> extensions) {
        BusinessAgent agent = build(agentType);
        if (agent == null) {
            return AgentResult.builder()
                    .success(false)
                    .message("未注册的智能体类型: " + agentType + "（已注册: " + registeredTypes() + "）")
                    .output(input)
                    .build();
        }
        try (agent) {
            Map<String, Object> ext = new java.util.LinkedHashMap<>();
            if (extensions != null) {
                ext.putAll(extensions);
            }
            if (agent.blueprint().stopCondition() != null) {
                ext.put(com.halalive.agentic.orchestration.StopCondition.KEY, agent.blueprint().stopCondition());
            }
            // 记忆需要 Session 才生效（ReAct/ToolCall 里 memoryBridge 依赖 ctx.session）。
            // 调用方没给会话时补一个 transient 会话，并把作用域固定到蓝图 id，
            // 避免缺省落到带随机实例后缀的 /agent:<type>:<instance> 导致跨执行命中不到。
            com.halalive.agentic.session.Session session =
                    com.halalive.agentic.session.Session.builder()
                            .id(com.halalive.agentic.session.SessionId.of("session-" + taskId))
                            .agentId(com.halalive.agentic.agent.AgentId.of(agentType, taskId))
                            .state(com.halalive.agentic.agent.AgentState.IDLE)
                            .extensions(new java.util.HashMap<>(ext))
                            .createdAt(java.time.Instant.now())
                            .updatedAt(java.time.Instant.now())
                            .build();
            java.util.Map<String, Object> memExt = session.getExtensions();
            com.halalive.agentic.blueprint.AgentBlueprint bp = agent.blueprint();
            memExt.putIfAbsent(com.halalive.agentic.session.SessionMemoryBridge.KEY_SPACE,
                    com.halalive.agentic.memory.model.MemorySpaces.normalize(bp.space()));
            if (bp.id() != null && !bp.id().isBlank()) {
                // 带上 GLOBAL/租户前缀，祖先路径 IN 查询才能命中 /g:halalive 与 /g:halalive/t:<tenant> 的规则/词表
                memExt.putIfAbsent(com.halalive.agentic.session.SessionMemoryBridge.KEY_SCOPE,
                        "/g:halalive/t:" + bp.tenantId() + "/agent:" + bp.id());
            }
            AgentContext ctx = AgentContext.builder()
                    .taskId(taskId)
                    .input(input != null ? input : Map.of())
                    .session(session)
                    .toolRegistry(agent.tools())
                    .extensions(ext)
                    .build();
            long started = System.currentTimeMillis();
            // 必须走 BusinessAgent 装配好的引擎（ReAct/ToolCall/…），
            // 直接调 agent.agent().execute() 会命中 DefaultAgent「no execution engine」短路，
            // 表现为毫秒级 success=true 但模型一次都没调。
            AgentResult result = agent.engine().execute(agent.agent(), ctx).join();
            long ms = System.currentTimeMillis() - started;
            if (result != null && !result.isSuccess()) {
                log.warn(LOG_TAG + " executed with failure: type={} task={} ms={} msg={}",
                        agentType, taskId, ms, result.getMessage());
            } else {
                log.debug(LOG_TAG + " executed: type={} task={} ms={}", agentType, taskId, ms);
            }
            return result;
        }
    }

    /** 后台目录页：有哪些智能体、能用哪些工具、用哪个模型。 */
    public List<Map<String, Object>> describeAll() {
        return registry.list().stream().map(bp -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("agentType", bp.id());
            m.put("displayName", bp.displayName());
            m.put("category", bp.category());
            m.put("description", bp.description());
            m.put("model", bp.model());
            m.put("version", null);
            m.put("executionMode", bp.mode() == null ? null : bp.mode().name());
            m.put("capabilities", List.of());
            m.put("toolNames", bp.tools().stream().map(t -> t.getDefinition().getName()).toList());
            m.put("toolCount", bp.tools().size());
            return m;
        }).toList();
    }

    public List<String> registeredTypes() {
        return registry.list().stream().map(AgentBlueprint::id).toList();
    }
}
