/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.session;

/**
 * 会话窗口策略：把「保留多少轮、多少 token、要不要摘要」外置成配置，和记忆系统的预算分开算。
 *
 * <p>两者不是一回事：</p>
 * <ul>
 *   <li>{@code maxMessages} 是<b>会话历史</b>窗口（L1 的 turns），超了滑出；</li>
 *   <li>记忆预算（{@code memory.budget.*}）是<b>提示词</b>里注入的长期记忆字数，超了截断。</li>
 * </ul>
 *
 * <p>默认 12 轮 / 3000 token / 开摘要，与 Redis 会话窗口的 12 条一致。</p>
 *
 * @author devon
 */
public final class MemorySessionStrategy implements MemoryStrategy {

    private final int maxMessages;
    private final int maxTokens;
    private final boolean summarize;

    public MemorySessionStrategy() {
        this(12, 3000, true);
    }

    public MemorySessionStrategy(int maxMessages, int maxTokens, boolean summarize) {
        this.maxMessages = maxMessages <= 0 ? 12 : maxMessages;
        this.maxTokens = Math.max(maxTokens, 0);
        this.summarize = summarize;
    }

    @Override
    public int maxMessages() {
        return maxMessages;
    }

    @Override
    public int maxTokens() {
        return maxTokens;
    }

    @Override
    public boolean useSummarization() {
        return summarize;
    }

    @Override
    public String name() {
        return "memory:" + maxMessages + "turns/" + maxTokens + "tok" + (summarize ? "/summary" : "");
    }
}
