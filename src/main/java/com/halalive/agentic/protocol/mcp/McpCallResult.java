/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

/**
 * MCP {@code tools/call} 的结果：文本内容 + 是否协议层错误标记（{@code isError}）。
 *
 * @param isError 工具执行是否失败（MCP 结果里的 isError）
 * @param text    文本化结果（content 里 text 项的拼接）
 * @author devon
 */
public record McpCallResult(boolean isError, String text) {
}
