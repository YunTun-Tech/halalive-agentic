/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.plan.LlmPlanner;
import com.halalive.agentic.orchestration.plan.PlanExecuteEngine;
import com.halalive.agentic.orchestration.plan.ReActStepExecutor;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.orchestration.react.ReActEngine;
import com.halalive.agentic.orchestration.reflection.ReflectionEngine;
import com.halalive.agentic.orchestration.selfconsistency.SelfConsistencyEngine;
import com.halalive.agentic.orchestration.toolcall.ToolCallEngine;
import com.halalive.agentic.session.SessionMemoryBridge;

/**
 * 按模式装配引擎：业务说 {@code mode}，这里给出对应实现。
 *
 * <p>新增模式 = 在 {@link ExecutionMode} 加枚举 + 这里加一个 case，
 * 业务代码不用动。</p>
 *
 * @author devon
 */
public final class EngineFactory {

    private EngineFactory() {
    }

    /**
     * @throws IllegalArgumentException WORKFLOW 需要业务自己定义 DAG，不能通用装配
     */
    public static AgentEngine create(ExecutionMode mode, FunctionCallingModel llm, String model,
                                     SessionMemoryBridge bridge, ModeOptions options) {
        ModeOptions o = options == null ? ModeOptions.defaults() : options;
        return switch (mode) {
            case REACT -> new ReActEngine(llm, bridge, o.maxSteps(), o.temperature(), o.toolTimeoutMs());
            case TOOL_CALLING -> new ToolCallEngine(llm, bridge, o.toolRounds(), o.temperature(), o.toolTimeoutMs());
            case PLAN_EXECUTE -> new PlanExecuteEngine(
                    new LlmPlanner(llm, model, o.maxPlanSteps()),
                    new ReActStepExecutor(new ReActEngine(llm, bridge, o.maxSteps(), o.temperature(), o.toolTimeoutMs())),
                    bridge, o.maxPlanSteps(), o.maxReplans());
            case REFLECTION -> ReflectionEngine.withDefaults(llm, model, bridge, o.reflectRounds(), o.temperature());
            case SELF_CONSISTENCY -> new SelfConsistencyEngine(llm, bridge, o.samples(), Math.max(0.7, o.temperature()));
            case WORKFLOW -> throw new IllegalArgumentException(
                    "WORKFLOW 需要业务定义 WorkflowDefinition，请直接使用 WorkflowEngine");
        };
    }
}
