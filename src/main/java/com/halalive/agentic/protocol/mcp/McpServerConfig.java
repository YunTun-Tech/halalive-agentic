/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 标准协议③：MCP server 配置（宿主在 yaml / tb_system_config 里声明，按配置建 McpClient + McpToolSource）。
 *
 * @author devon
 */
@Data
@Builder
public class McpServerConfig {

    /** server 名，同时作为工具 tag 前缀 mcp:&lt;name&gt;。 */
    private String name;

    @Builder.Default
    private TransportType transport = TransportType.STDIO;

    /** STDIO：启动命令与参数（如 npx / uvx / 自研二进制）。 */
    private String command;
    @Builder.Default
    private List<String> args = List.of();
    @Builder.Default
    private Map<String, String> env = Map.of();

    /** HTTP：MCP endpoint 地址与附加请求头（鉴权头等）。 */
    private String url;
    @Builder.Default
    private Map<String, String> headers = Map.of();

    /** 单次请求超时（毫秒），0 用默认值。 */
    private long timeoutMs;

    /** 是否启用（false 不建连、不注册工具）。 */
    @Builder.Default
    private boolean enabled = true;

    public enum TransportType {
        STDIO,
        HTTP
    }
}
