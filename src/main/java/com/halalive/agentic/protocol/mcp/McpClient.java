/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

import java.util.List;
import java.util.Map;

/**
 * 标准协议③：MCP 客户端（一个 MCP server 一个客户端）。
 *
 * <p>对应协议方法：{@code initialize}、{@code tools/list}、{@code tools/call}、
 * {@code resources/list}、{@code prompts/list}。工具侧经 {@link McpTool} 桥接进框架
 * {@code capability.ToolRegistry}，智能体无需感知远端。</p>
 *
 * @author devon
 */
public interface McpClient extends AutoCloseable {

    /** 该客户端连接的 MCP server 名（配置里的 name）。 */
    String serverName();

    /** 握手（initialize + notifications/initialized）；可重复调用。 */
    void initialize();

    /** {@code tools/list}。 */
    List<McpToolInfo> listTools();

    /** {@code tools/call}。 */
    McpCallResult callTool(String toolName, Map<String, Object> arguments);

    /** {@code resources/list}；不支持时返回空清单。 */
    default List<Map<String, Object>> listResources() {
        return List.of();
    }

    /** {@code resources/read}；不支持时抛 {@link UnsupportedOperationException}。 */
    default Map<String, Object> readResource(String uri) {
        throw new UnsupportedOperationException("resources not supported by " + serverName());
    }

    /** {@code prompts/list}；不支持时返回空清单。 */
    default List<Map<String, Object>> listPrompts() {
        return List.of();
    }

    @Override
    void close();
}
