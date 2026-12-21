/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.protocol.toolcalling.ToolSource;

import java.util.ArrayList;
import java.util.List;

/**
 * 标准协议③：把一个 MCP server 的工具清单整体接进框架 {@code ToolRegistry}（实现 {@link ToolSource}）。
 *
 * @author devon
 */
public class McpToolSource implements ToolSource {

    private final String serverName;
    private final McpClient client;

    public McpToolSource(String serverName, McpClient client) {
        this.serverName = serverName;
        this.client = client;
    }

    @Override
    public String name() {
        return serverName;
    }

    @Override
    public List<Tool> discover() {
        client.initialize();
        List<Tool> out = new ArrayList<>();
        for (McpToolInfo info : client.listTools()) {
            out.add(new McpTool(serverName, info, client));
        }
        return out;
    }
}
