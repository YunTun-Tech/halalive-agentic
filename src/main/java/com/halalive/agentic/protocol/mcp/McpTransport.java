/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.mcp;

import java.util.Map;

/**
 * 标准协议③：MCP 传输层（JSON-RPC 2.0 帧的发送与接收）。
 *
 * <p>实现按部署形态选：stdio（子进程，进程内连 stdio 管道）、HTTP（Streamable HTTP / SSE 远端）。
 * 传输层只负责「发一条 JSON-RPC 请求拿回 result」，不关心 MCP 业务方法。</p>
 *
 * @author devon
 */
public interface McpTransport extends AutoCloseable {

    /** 建连（stdio 拉起子进程 / HTTP 校验可达）。重复调用应幂等。 */
    void connect();

    boolean isConnected();

    /**
     * 发送一条 JSON-RPC 请求并等待响应，返回 {@code result} 对象。
     *
     * @param method MCP 方法名，如 {@code tools/list}、{@code tools/call}
     * @param params 参数（可为 null）
     * @throws McpException 传输失败或 JSON-RPC {@code error}
     */
    Map<String, Object> request(String method, Map<String, Object> params);

    /** 发送一条 JSON-RPC 通知（无响应，如 {@code notifications/initialized}）。 */
    default void notify(String method, Map<String, Object> params) {
        throw new UnsupportedOperationException("notifications not supported by this transport");
    }

    @Override
    void close();
}
