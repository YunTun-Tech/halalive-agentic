/**
 * Workflow 模式：显式 DAG 的多步骤编排。
 *
 * <pre>
 * WorkflowDefinition   节点 + 依赖 + failFast，构造期校验（未知依赖/成环/重复 id）
 * WorkflowNode         节点契约：id / dependsOn / execute / 重试 / 超时 / 条件执行
 * WorkflowState        共享状态：输入 + 各节点产出 + 错误 + SKIP 哨兵
 * WorkflowEngine       调度：依赖就绪即执行，无依赖并行，失败按策略处理
 * nodes/               现成节点：AgentNode（跑智能体）、ToolNode（直接调工具）
 * </pre>
 *
 * <p>适用：流程确定的链路（背调 → 报价 → 生成单证 → 发邮件），
 * 每一步可单独重试、单独看结果。</p>
 */
package com.halalive.agentic.orchestration.workflow;
