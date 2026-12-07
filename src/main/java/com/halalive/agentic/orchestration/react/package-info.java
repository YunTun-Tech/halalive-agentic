/**
 * ReAct 模式：单智能体的「思考—行动—观察」循环。
 *
 * <pre>
 * ReActEngine   循环控制：步数上限、工具调用、观察回灌、记忆注入
 * LlmClient     模型抽象（供应商实现放下游模块）
 * </pre>
 *
 * <p>适用：开放式任务（客服对话、客户背调、找资料），路径由模型决定。</p>
 */
package com.halalive.agentic.orchestration.react;
