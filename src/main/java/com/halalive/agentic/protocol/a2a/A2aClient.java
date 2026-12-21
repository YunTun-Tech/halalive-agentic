/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

/**
 * 标准协议④：A2A 出站客户端（本框架调远端智能体）。
 *
 * <p>对应 JSON-RPC 方法：{@code message/send}、{@code tasks/get}、{@code tasks/cancel}；
 * AgentCard 走 {@code GET {baseUrl}/.well-known/agent.json}。实现按 HTTP 调用即可，
 * 远端智能体不作为模型调用处理（与 function calling 无关）。</p>
 *
 * @author devon
 */
public interface A2aClient {

    /** 读取远端 AgentCard。 */
    A2aAgentCard resolveAgentCard(String baseUrl);

    /** {@code message/send}：发一条消息，返回任务（同步完成后 state=COMPLETED）。 */
    A2aTask sendMessage(String baseUrl, A2aMessage message);

    /** {@code tasks/get}。 */
    A2aTask getTask(String baseUrl, String taskId);

    /** {@code tasks/cancel}。 */
    A2aTask cancelTask(String baseUrl, String taskId);
}
