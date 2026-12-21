/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 智能体四类标准协议接口（新代码一律指向这里）。
 *
 * <p>框架把「模型怎么调工具」「工具怎么定义与执行」「外部工具服务器怎么接」「智能体之间怎么对话」
 * 四件事分成四个标准子包，新增实现/新增业务只实现标准接口，不再复制适配代码：</p>
 *
 * <ul>
 *   <li>{@code protocol.functioncalling}：模型侧 function calling / tool calling 调用协议
 *       —— {@code FunctionCallingModel}（一次补全 + tool_calls）、{@code ToolCallingMode}（原生 tools / 文本模拟）、
 *       {@code ToolCallTextCodec} + {@code PromptFunctionCallingModel}（无原生 tools 供应商的标准适配骨架）。</li>
 *   <li>{@code protocol.toolcalling}：工具调用协议 —— 工具定义/注册/执行沿用
 *       {@code capability.Tool} / {@code ToolDefinition} / {@code ToolRegistry}，外部工具来源实现
 *       {@code ToolSource}；编排走 {@code orchestration.toolcall.ToolCallEngine}（TOOL_CALLING）/ {@code ReActEngine}。</li>
 *   <li>{@code protocol.mcp}：Model Context Protocol（JSON-RPC 2.0：initialize / tools/list / tools/call /
 *       resources/* / prompts/*），MCP 工具经 {@code McpTool} 桥接进 {@code ToolRegistry}。</li>
 *   <li>{@code protocol.a2a}：Agent2Agent 协议（AgentCard / message / task），出站 {@code A2aClient}、
 *       入站 {@code A2aAgentExecutor}，编排仍走 {@code dispatch.AgentDispatcher}。</li>
 * </ul>
 *
 * <p>历史遗留的重复/旧位置（已标 {@code @Deprecated}，不删除，兼容现有调用，新代码不要再引用）：</p>
 * <ul>
 *   <li>{@code orchestration.llm.LlmClient} → 标准 {@code protocol.functioncalling.FunctionCallingModel}</li>
 *   <li>{@code agent.AgentCard} → 标准 {@code protocol.a2a.A2aAgentCard}</li>
 *   <li>{@code capability.ToolDefinition#parameters}（List&lt;ParameterDef&gt;）→ 标准 {@code inputSchemaJson}（JSON Schema）</li>
 *   <li>宿主模块里的 {@code TextLlmClient} / {@code ToolCallJsonRepair} 拷贝 → 标准
 *       {@code PromptFunctionCallingModel} / {@code ToolCallTextCodec} / {@code ToolCallJsonRepair}</li>
 * </ul>
 */
package com.halalive.agentic.protocol;
