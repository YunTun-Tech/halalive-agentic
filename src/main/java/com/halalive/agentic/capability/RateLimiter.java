/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.capability;

/**
 * 频率限制：按 key 计数，超限拒绝。
 *
 * <p>框架给内存实现；生产可换成 Redis 令牌桶（多实例共享额度）。</p>
 *
 * @author devon
 */
public interface RateLimiter {

    /**
     * @param key          限流维度（工具名 / 工具名+会话）
     * @param permitsPerMinute 每分钟允许次数
     * @return true = 放行
     */
    boolean tryAcquire(String key, int permitsPerMinute);
}
