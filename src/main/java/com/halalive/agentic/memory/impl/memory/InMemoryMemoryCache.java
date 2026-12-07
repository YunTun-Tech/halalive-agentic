/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.memory;

import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.SessionWindow;
import com.halalive.agentic.memory.spi.MemoryCache;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * L1 缓存的内存实现：语义等价于 Redis（TTL + 会话窗口 + 分布式锁）。
 *
 * <p>生产替换成 Redis 实现时保持同一契约：窗口最多 {@code maxTurns} 条、按时间升序、
 * 过期的键视同不存在、锁用 {@code NX PX} 语义。</p>
 *
 * @author devon
 */
public final class InMemoryMemoryCache implements MemoryCache {

    private static final class Entry<T> {
        final T value;
        final long expiresAt;

        Entry(T value, long expiresAt) {
            this.value = value;
            this.expiresAt = expiresAt;
        }

        boolean alive(long now) {
            return expiresAt == 0 || expiresAt > now;
        }
    }

    private final Map<Long, Entry<SessionWindow>> windows = new ConcurrentHashMap<>();
    private final Map<String, Entry<List<MemoryRecord>>> scopes = new ConcurrentHashMap<>();
    private final Map<String, Long> locks = new ConcurrentHashMap<>();
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    @Override
    public Optional<SessionWindow> window(long sessionRefId) {
        Entry<SessionWindow> e = windows.get(sessionRefId);
        if (e == null || !e.alive(System.currentTimeMillis())) {
            windows.remove(sessionRefId);
            misses.incrementAndGet();
            return Optional.empty();
        }
        hits.incrementAndGet();
        return Optional.of(e.value);
    }

    @Override
    public void appendTurn(long sessionRefId, MemoryTurn turn, int maxTurns, Duration ttl) {
        long now = System.currentTimeMillis();
        SessionWindow current = window(sessionRefId).orElseGet(SessionWindow::empty);
        SessionWindow next = current.withTurn(turn, maxTurns <= 0 ? 12 : maxTurns);
        windows.put(sessionRefId, new Entry<>(next, now + ttl.toMillis()));
    }

    @Override
    public Optional<List<MemoryRecord>> getScope(String cacheKey) {
        Entry<List<MemoryRecord>> e = scopes.get(cacheKey);
        if (e == null || !e.alive(System.currentTimeMillis())) {
            scopes.remove(cacheKey);
            misses.incrementAndGet();
            return Optional.empty();
        }
        hits.incrementAndGet();
        return Optional.of(e.value);
    }

    @Override
    public void putScope(String cacheKey, List<MemoryRecord> records, Duration ttl) {
        scopes.put(cacheKey, new Entry<>(List.copyOf(records),
                ttl.isZero() || ttl.isNegative() ? 0 : System.currentTimeMillis() + ttl.toMillis()));
    }

    @Override
    public void invalidate(String cacheKey) {
        if (cacheKey == null) {
            return;
        }
        scopes.remove(cacheKey);
    }

    /** 清掉某空间前缀的全部缓存（空间级失效）。 */
    public void invalidateSpace(String space) {
        scopes.keySet().removeIf(k -> k.startsWith(space + "|"));
    }

    @Override
    public boolean tryLock(String key, Duration ttl) {
        long now = System.currentTimeMillis();
        long expiresAt = now + ttl.toMillis();
        Long prev = locks.putIfAbsent(key, expiresAt);
        if (prev == null) {
            return true;
        }
        if (prev < now && locks.replace(key, prev, expiresAt)) {
            return true;
        }
        return false;
    }

    @Override
    public void unlock(String key) {
        if (key != null) {
            locks.remove(key);
        }
    }

    public double hitRate() {
        long h = hits.get();
        long m = misses.get();
        return h + m == 0 ? 0 : (double) h / (h + m);
    }

    public void clear() {
        windows.clear();
        scopes.clear();
        locks.clear();
    }
}
