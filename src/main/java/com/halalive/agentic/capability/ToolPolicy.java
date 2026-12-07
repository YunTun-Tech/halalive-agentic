/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.capability;

import java.time.Duration;

/**
 * 单个工具的治理策略：超时、结果大小、频率、单次运行调用次数。
 *
 * <p>默认值偏保守；查库类可放宽超时，发消息类要收紧频率。</p>
 *
 * @param timeout           单次执行超时
 * @param maxResultChars    结果最大字符数（超出截断并标注）
 * @param rateLimitPerMinute 每分钟最多调用次数（0 = 不限）
 * @param maxCallsPerRun    单次会话/运行最多调用次数（0 = 不限）
 *
 * @author devon
 */
public record ToolPolicy(Duration timeout, int maxResultChars, int rateLimitPerMinute, int maxCallsPerRun) {

    public ToolPolicy {
        timeout = timeout == null || timeout.isZero() || timeout.isNegative()
                ? Duration.ofSeconds(30) : timeout;
        maxResultChars = maxResultChars <= 0 ? 8000 : maxResultChars;
        rateLimitPerMinute = Math.max(0, rateLimitPerMinute);
        maxCallsPerRun = Math.max(0, maxCallsPerRun);
    }

    public static ToolPolicy defaults() {
        return new ToolPolicy(Duration.ofSeconds(30), 8000, 60, 0);
    }

    /** 快查询：5 秒、小结果。 */
    public static ToolPolicy fast() {
        return new ToolPolicy(Duration.ofSeconds(5), 2000, 120, 0);
    }

    /** 重任务（生成文档、抓网页）：2 分钟、大结果、低频。 */
    public static ToolPolicy heavy() {
        return new ToolPolicy(Duration.ofMinutes(2), 20000, 10, 0);
    }

    public ToolPolicy withMaxCallsPerRun(int max) {
        return new ToolPolicy(timeout, maxResultChars, rateLimitPerMinute, max);
    }
}
