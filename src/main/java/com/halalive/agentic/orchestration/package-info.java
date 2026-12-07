/**
 * 编排层：一个接口 + 按「执行模式」分的子包。
 *
 * <pre>
 * orchestration/
 * ├── AgentEngine.java     统一入口：execute(agent, context) → AgentResult
 * ├── react/               单智能体推理循环（Thought → Action → Observation）
 * ├── workflow/            多步骤编排（DAG / 并行 / 条件 / 重试）
 * ├── plan/                先规划再执行（Plan-and-Execute，失败重规划）
 * ├── toolcall/            函数调用模式（一轮工具调用后收口）
 * ├── reflection/          反思模式（草稿→评审→修订）
 * ├── selfconsistency/     自一致性（多次采样取多数）
 * └── （后续）critic/      规则护栏评审器
 * </pre>
 *
 * <p>为什么按模式分子包：三种模式的失败语义、可观测点、调试方式完全不同——
 * ReAct 看的是步数与工具回灌，Workflow 看的是节点依赖与状态快照，
 * Planner 看的是子任务拆分。混在一个包里，改 A 容易碰坏 B。</p>
 *
 * <p>新增模式 = 新建子包实现 {@link com.halalive.agentic.orchestration.AgentEngine}，
 * 不改既有包。</p>
 */
package com.halalive.agentic.orchestration;
