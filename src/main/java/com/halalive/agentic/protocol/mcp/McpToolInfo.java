/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

/**
 * MCP {@code tools/list} 返回的工具元信息（inputSchema 为 JSON Schema 文本，直接落
 * {@code ToolDefinition.inputSchemaJson}）。
 *
 * @param name            工具名
 * @param description     工具描述
 * @param inputSchemaJson 输入 JSON Schema（可为 null）
 * @author devon
 */
public record McpToolInfo(String name, String description, String inputSchemaJson) {
}
