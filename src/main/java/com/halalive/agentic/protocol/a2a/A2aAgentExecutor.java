/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

/**
 * 标准协议④：A2A 入站执行器（本框架对外提供 A2A 服务）。
 *
 * <p>HTTP 端点（{@code /.well-known/agent.json} + JSON-RPC）把请求转成本接口，由宿主用
 * {@code dispatch.AgentDispatcher} 在内部执行智能体，再把结果映射成 {@link A2aTask}。</p>
 *
 * @author devon
 */
public interface A2aAgentExecutor {

    /** 对外声明的 AgentCard（技能由宿主蓝图/工具清单生成）。 */
    A2aAgentCard agentCard();

    /** {@code message/send}：执行一条消息，返回任务状态。 */
    A2aTask handleMessage(A2aMessage message);

    /** {@code tasks/get}。 */
    A2aTask getTask(String taskId);

    /** {@code tasks/cancel}。 */
    A2aTask cancelTask(String taskId);
}
