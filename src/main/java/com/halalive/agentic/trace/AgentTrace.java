/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.List;

/**
 * 一次执行的轨迹：回答"为什么这么答"需要的最小集合。
 *
 * <p>不存全量消息（体积大、含敏感内容），只存：输入、输出、步数、工具调用摘要、
 * token、耗时、成败、错误。要看细节再按 id 关联会话与记忆。</p>
 *
 * @param id               轨迹 id
 * @param agentId          智能体
 * @param mode             执行模式
 * @param sessionId        会话（可为空）
 * @param input            用户输入
 * @param output           最终回答
 * @param steps            循环步数
 * @param toolCalls        工具调用摘要（name + 成败 + 参数摘要）
 * @param promptTokens     输入 token
 * @param completionTokens 输出 token
 * @param success          是否成功
 * @param error            失败原因
 * @param startedAt        开始时间 epoch millis
 * @param elapsedMs        耗时
 *
 * @author devon
 */
public record AgentTrace(String id,
                         String agentId,
                         String mode,
                         String sessionId,
                         String input,
                         String output,
                         int steps,
                         List<ToolCallTrace> toolCalls,
                         long promptTokens,
                         long completionTokens,
                         boolean success,
                         String error,
                         long startedAt,
                         long elapsedMs) {

    public long totalTokens() {
        return promptTokens + completionTokens;
    }

    /** 单次工具调用摘要。 */
    public record ToolCallTrace(String name, boolean success, String error) {
    }
}
