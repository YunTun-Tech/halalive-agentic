/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.react;

import com.halalive.agentic.agent.AgentResult;

import java.util.Map;

/**
 * 智能体级流式回调：比模型级多两类事件——工具调用与工具结果。
 *
 * <p>前端典型用法：{@code onToken} 直接 append；{@code onToolCall} 显示"正在查订单…"；
 * {@code onFinish} 收尾并落库。</p>
 *
 * @author devon
 */
public interface AgentStreamSink {

    default void onToken(String delta) {
    }

    default void onToolCall(String name, Map<String, Object> arguments) {
    }

    default void onToolResult(String name, boolean success, Object data) {
    }

    default void onFinish(AgentResult result) {
    }

    default void onError(Throwable error) {
    }
}
