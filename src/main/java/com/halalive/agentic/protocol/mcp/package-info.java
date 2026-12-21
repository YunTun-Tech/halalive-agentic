/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 标准协议③：MCP（Model Context Protocol）—— 把外部工具服务器接进框架工具生态。
 *
 * <p>层次：{@link com.halalive.agentic.protocol.mcp.McpTransport}（JSON-RPC 2.0 传输：stdio / HTTP）
 * → {@link com.halalive.agentic.protocol.mcp.McpClient}（initialize / tools/list / tools/call / resources / prompts）
 * → {@link com.halalive.agentic.protocol.mcp.McpTool}（桥成框架 {@code Tool}）
 * → {@link com.halalive.agentic.protocol.mcp.McpToolSource}（整体注册进 {@code ToolRegistry}）。</p>
 *
 * <p>协议方法名与字段按 MCP 规范（JSON-RPC 2.0）：{@code initialize}、
 * {@code notifications/initialized}、{@code tools/list}、{@code tools/call}（参数 {@code name} + {@code arguments}）。</p>
 */
package com.halalive.agentic.protocol.mcp;
