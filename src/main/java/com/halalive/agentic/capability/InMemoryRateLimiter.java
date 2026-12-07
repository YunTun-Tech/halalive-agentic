/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.capability;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存令牌桶：按分钟窗口懒重置。
 *
 * <p>单机有效；多实例部署时每个实例各自计数，额度会被放大 N 倍——
 * 需要全局额度就换 Redis 实现（接口不变）。</p>
 *
 * @author devon
 */
public final class InMemoryRateLimiter implements RateLimiter {

    private static final class Window {
        volatile long minuteBucket;
        final java.util.concurrent.atomic.AtomicInteger used = new java.util.concurrent.atomic.AtomicInteger();
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    @Override
    public boolean tryAcquire(String key, int permitsPerMinute) {
        if (permitsPerMinute <= 0) {
            return true;
        }
        long bucket = System.currentTimeMillis() / 60_000;
        Window w = windows.computeIfAbsent(key, k -> new Window());
        synchronized (w) {
            if (w.minuteBucket != bucket) {
                w.minuteBucket = bucket;
                w.used.set(0);
            }
            if (w.used.get() >= permitsPerMinute) {
                return false;
            }
            w.used.incrementAndGet();
            return true;
        }
    }

    public void reset() {
        windows.clear();
    }
}
