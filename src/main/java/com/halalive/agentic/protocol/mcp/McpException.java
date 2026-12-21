/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

/**
 * MCP（Model Context Protocol）调用失败（传输断连、协议错误、超时、JSON-RPC error）。
 *
 * @author devon
 */
public class McpException extends RuntimeException {

    public McpException(String message) {
        super(message);
    }

    public McpException(String message, Throwable cause) {
        super(message, cause);
    }
}
