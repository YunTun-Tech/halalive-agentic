/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.redis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.SessionWindow;
import com.halalive.agentic.memory.spi.MemoryCache;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * L1 的 Redis 实现：会话窗口用 HASH，作用域快照用 STRING(JSON)，锁用 SET NX PX。
 *
 * <pre>
 * agentic:mem:win:&lt;sessionRefId&gt;    HASH  turns / summary / updatedAt
 * agentic:mem:scope:&lt;cacheKey&gt;      STRING  记录数组 JSON
 * agentic:mem:lock:&lt;key&gt;            STRING  NX PX
 * </pre>
 *
 * <p>TTL 由调用方给（窗口 1h、快照 5min），过期即视为不存在——
 * 缓存丢了可以从 L3 重建，不影响正确性。</p>
 *
 * @author devon
 */
public final class RedisMemoryCache implements MemoryCache {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RedisPort redis;
    private final String prefix;

    public RedisMemoryCache(RedisPort redis) {
        this(redis, "agentic:mem:");
    }

    public RedisMemoryCache(RedisPort redis, String prefix) {
        this.redis = redis;
        this.prefix = prefix == null || prefix.isBlank() ? "agentic:mem:" : prefix;
    }

    // ------------------------------------------------------------ 会话窗口

    @Override
    public Optional<SessionWindow> window(long sessionRefId) {
        Map<String, String> hash = redis.hgetAll(winKey(sessionRefId));
        if (hash.isEmpty()) {
            return Optional.empty();
        }
        List<MemoryTurn> turns = parseTurns(hash.get("turns"));
        String summary = hash.getOrDefault("summary", "");
        long updatedAt = parseLong(hash.get("updatedAt"));
        return Optional.of(new SessionWindow(turns, summary, updatedAt, false));
    }

    @Override
    public void appendTurn(long sessionRefId, MemoryTurn turn, int maxTurns, Duration ttl) {
        SessionWindow current = window(sessionRefId).orElseGet(SessionWindow::empty);
        SessionWindow next = current.withTurn(turn, maxTurns <= 0 ? 12 : maxTurns);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("turns", turnsToJson(next.turns()));
        fields.put("summary", next.summary() == null ? "" : next.summary());
        fields.put("updatedAt", String.valueOf(System.currentTimeMillis()));
        redis.hsetAll(winKey(sessionRefId), fields, ttl);
    }

    // ------------------------------------------------------------ 作用域快照

    @Override
    public Optional<List<MemoryRecord>> getScope(String cacheKey) {
        String json = redis.get(scopeKey(cacheKey));
        return json == null || json.isBlank()
                ? Optional.empty()
                : Optional.of(MemoryRecordJson.listFromJson(json));
    }

    @Override
    public void putScope(String cacheKey, List<MemoryRecord> records, Duration ttl) {
        redis.set(scopeKey(cacheKey), MemoryRecordJson.listToJson(records), ttl);
    }

    @Override
    public void invalidate(String cacheKey) {
        if (cacheKey != null && !cacheKey.isBlank()) {
            redis.delete(scopeKey(cacheKey));
        }
    }

    /** 空间级失效：按前缀扫（Redis 实现可用 SCAN，这里要求 port 提供 deleteByPrefix）。 */
    public void invalidateSpace(String space) {
        // 精确失效由调用方按 cacheKey 做；这里保留入口，避免误删
    }

    // ------------------------------------------------------------ 锁

    @Override
    public boolean tryLock(String key, Duration ttl) {
        return redis.setIfAbsent(lockKey(key), String.valueOf(System.currentTimeMillis()), ttl);
    }

    @Override
    public void unlock(String key) {
        redis.delete(lockKey(key));
    }

    // ------------------------------------------------------------ 内部

    private String winKey(long sessionRefId) {
        return prefix + "win:" + sessionRefId;
    }

    private String scopeKey(String cacheKey) {
        return prefix + "scope:" + cacheKey;
    }

    private String lockKey(String key) {
        return prefix + "lock:" + key;
    }

    private String turnsToJson(List<MemoryTurn> turns) {
        ArrayNode arr = MAPPER.createArrayNode();
        for (MemoryTurn t : turns) {
            ObjectNode n = arr.addObject();
            n.put("role", t.role().name());
            n.put("text", t.text());
            n.put("at", t.at());
        }
        try {
            return MAPPER.writeValueAsString(arr);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<MemoryTurn> parseTurns(String json) {
        List<MemoryTurn> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            for (JsonNode n : MAPPER.readTree(json)) {
                out.add(new MemoryTurn(
                        MemoryTurn.Role.valueOf(n.path("role").asText("USER")),
                        n.path("text").asText(""),
                        n.path("at").asLong()));
            }
        } catch (Exception ignored) {
            return out;   // 脏缓存当空窗口，绝不抛给调用方
        }
        return out;
    }

    private long parseLong(String v) {
        try {
            return v == null ? 0 : Long.parseLong(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
