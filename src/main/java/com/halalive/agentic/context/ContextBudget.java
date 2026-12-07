/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.context;

/**
 * 上下文预算：历史留多少、单条工具结果截多长。
 *
 * @param maxPromptTokens        整个提示词的 token 预算（system + 历史 + 用户输入）
 * @param keepRecentMessages     至少保留的最近消息条数（保证连贯性，优先于预算）
 * @param maxToolObservationChars 单条工具观察的最大字符数（超出截断并标注）
 *
 * @author devon
 */
public record ContextBudget(int maxPromptTokens, int keepRecentMessages, int maxToolObservationChars) {

    public ContextBudget {
        maxPromptTokens = maxPromptTokens <= 0 ? 6000 : maxPromptTokens;
        keepRecentMessages = keepRecentMessages <= 0 ? 4 : keepRecentMessages;
        maxToolObservationChars = maxToolObservationChars <= 0 ? 2000 : maxToolObservationChars;
    }

    public static ContextBudget defaults() {
        return new ContextBudget(6000, 4, 2000);
    }

    public static ContextBudget small() {
        return new ContextBudget(2000, 2, 500);
    }
}
