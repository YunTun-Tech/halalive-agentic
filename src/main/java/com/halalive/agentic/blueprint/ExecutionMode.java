/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

/**
 * 执行模式：业务只选一个枚举，框架负责装配对应的引擎。
 *
 * <p>选型口径：</p>
 * <ul>
 *   <li>{@link #REACT} 路径不确定、边走边看（客服对话、找资料）</li>
 *   <li>{@link #TOOL_CALLING} 意图明确、工具固定（查订单、查库存）</li>
 *   <li>{@link #PLAN_EXECUTE} 多步、要给人看或人审（背调、报价准备）</li>
 *   <li>{@link #REFLECTION} 输出质量优先（对外文案、合规表述）</li>
 *   <li>{@link #SELF_CONSISTENCY} 判定/分类（是否进口商、HS 归类）</li>
 *   <li>{@link #WORKFLOW} 流程固定、步骤间有明确依赖（用 WorkflowEngine 定义）</li>
 * </ul>
 *
 * @author devon
 */
public enum ExecutionMode {

    REACT("单智能体推理循环", true),
    TOOL_CALLING("函数调用：一轮工具后收口", true),
    PLAN_EXECUTE("先规划再执行，失败重规划", true),
    REFLECTION("草稿→评审→修订", false),
    SELF_CONSISTENCY("多次采样取多数", false),
    WORKFLOW("显式 DAG 编排", true);

    private final String description;
    private final boolean usesTools;

    ExecutionMode(String description, boolean usesTools) {
        this.description = description;
        this.usesTools = usesTools;
    }

    public String description() {
        return description;
    }

    /** 是否把工具清单交给模型（REFLECTION / SELF_CONSISTENCY 不出工具）。 */
    public boolean usesTools() {
        return usesTools;
    }
}
