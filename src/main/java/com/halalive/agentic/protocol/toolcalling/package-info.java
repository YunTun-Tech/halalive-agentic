/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 标准协议②：工具调用协议（工具定义 / 注册 / 执行 / 编排）。
 *
 * <p>工具契约沿用 {@code capability} 包（已经是标准形态，不另起一套）：</p>
 * <ul>
 *   <li>定义：{@code capability.ToolDefinition} —— schema 一律用 {@code inputSchemaJson}（JSON Schema，
 *       与 OpenAI tools / Anthropic / MCP 同一格式）；旧的 {@code parameters}（List&lt;ParameterDef&gt;）已标
 *       {@code @Deprecated}，仅兼容存量工具，新工具不要再写；</li>
 *   <li>实现：{@code capability.Tool}（{@code @AgenticTool} 注解可被 {@code ToolAutoRegistration} 自动注册）；</li>
 *   <li>注册：{@code capability.ToolRegistry}；外部来源（MCP 等）实现本包的 {@link
 *       com.halalive.agentic.protocol.toolcalling.ToolSource}；</li>
 *   <li>编排：{@code orchestration.toolcall.ToolCallEngine}（{@code ExecutionMode.TOOL_CALLING}）/
 *       {@code orchestration.react.ReActEngine}；</li>
 *   <li>治理：{@code capability.ToolGovernor} / {@code approval.ApprovalGate}。</li>
 * </ul>
 */
package com.halalive.agentic.protocol.toolcalling;
