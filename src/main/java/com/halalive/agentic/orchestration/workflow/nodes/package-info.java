/**
 * 工作流现成节点。
 *
 * <p>AgentNode：把一个 Agent 跑成一步（内部走 ReAct，可带记忆桥）；
 * ToolNode：直接调一个 Tool，不经过模型，适合确定性步骤。</p>
 */
package com.halalive.agentic.orchestration.workflow.nodes;
