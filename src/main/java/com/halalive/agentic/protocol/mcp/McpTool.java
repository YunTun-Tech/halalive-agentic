/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * 标准协议③：把一个 MCP 工具桥接成框架 {@link Tool}，注册进 {@code ToolRegistry} 后与本地工具同等参与
 * 工具调用、审批、限流和轨迹。
 *
 * @author devon
 */
public class McpTool implements Tool {

    private final String serverName;
    private final McpToolInfo info;
    private final McpClient client;
    private final ToolDefinition definition;

    public McpTool(String serverName, McpToolInfo info, McpClient client) {
        this.serverName = serverName;
        this.info = info;
        this.client = client;
        this.definition = ToolDefinition.builder()
                .name(info.name())
                .description(info.description() == null ? "" : info.description())
                .displayName(info.name())
                .inputSchemaJson(info.inputSchemaJson())
                .tags(Set.of("mcp", "mcp:" + serverName))
                .metadata(Map.of("mcp.server", serverName, "mcp.tool", info.name()))
                .build();
    }

    public String serverName() {
        return serverName;
    }

    @Override
    public ToolDefinition getDefinition() {
        return definition;
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        long t0 = System.currentTimeMillis();
        return CompletableFuture.supplyAsync(() -> {
            try {
                McpCallResult r = client.callTool(info.name(),
                        input == null || input.getArguments() == null ? Map.of() : input.getArguments());
                return ToolResult.builder()
                        .invocationId(input == null ? null : input.getInvocationId())
                        .success(r != null && !r.isError())
                        .data(r == null ? null : r.text())
                        .errorMessage(r != null && r.isError() ? r.text() : null)
                        .durationMs(System.currentTimeMillis() - t0)
                        .build();
            } catch (RuntimeException e) {
                return ToolResult.builder()
                        .invocationId(input == null ? null : input.getInvocationId())
                        .success(false)
                        .errorMessage(e.getMessage() == null ? e.toString() : e.getMessage())
                        .durationMs(System.currentTimeMillis() - t0)
                        .build();
            }
        });
    }
}
