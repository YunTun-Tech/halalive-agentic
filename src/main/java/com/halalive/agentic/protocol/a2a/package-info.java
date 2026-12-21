/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 标准协议④：A2A（Agent2Agent）—— 智能体之间互相发现与调用。
 *
 * <p>契约：{@link com.halalive.agentic.protocol.a2a.A2aAgentCard}（能力声明）、
 * {@link com.halalive.agentic.protocol.a2a.A2aMessage} / {@link com.halalive.agentic.protocol.a2a.A2aPart}（消息）、
 * {@link com.halalive.agentic.protocol.a2a.A2aTask} / {@link com.halalive.agentic.protocol.a2a.A2aTaskState}（任务）。</p>
 *
 * <p>出站实现 {@link com.halalive.agentic.protocol.a2a.A2aClient}（message/send、tasks/get、tasks/cancel），
 * 入站实现 {@link com.halalive.agentic.protocol.a2a.A2aAgentExecutor}，内部仍走 {@code dispatch.AgentDispatcher}。</p>
 *
 * <p>历史遗留的 {@code agent.AgentCard} 已标 {@code @Deprecated}，新代码用 {@code A2aAgentCard}。</p>
 */
package com.halalive.agentic.protocol.a2a;
