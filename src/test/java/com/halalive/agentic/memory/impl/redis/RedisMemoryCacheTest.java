package com.halalive.agentic.memory.impl.redis;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.ScopePath;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Redis 缓存：键名约定、窗口滑出、JSON 往返、锁语义、脏数据兜底。
 */
class RedisMemoryCacheTest {

    private final FakeRedis redis = new FakeRedis();
    private final RedisMemoryCache cache = new RedisMemoryCache(redis);

    @Test
    void windowAppendsAndEvictsOldest() {
        // maxTurns 是「轮」，一轮 = user + assistant 两条消息，因此保留 2 条
        cache.appendTurn(900001, new MemoryTurn(MemoryTurn.Role.USER, "一", 1), 1, Duration.ofHours(1));
        cache.appendTurn(900001, new MemoryTurn(MemoryTurn.Role.ASSISTANT, "二", 2), 1, Duration.ofHours(1));
        cache.appendTurn(900001, new MemoryTurn(MemoryTurn.Role.USER, "三", 3), 1, Duration.ofHours(1));

        var window = cache.window(900001).orElseThrow();
        assertEquals(2, window.turns().size());
        assertEquals("二", window.turns().get(0).text());
        assertEquals("三", window.turns().get(1).text());
        assertTrue(window.updatedAt() > 0);
        assertTrue(redis.hash.containsKey("agentic:mem:win:900001"));
    }

    @Test
    void scopeSnapshotRoundTripsAllFields() {
        MemoryRecord r = record();
        cache.putScope("cs|/t:halalive/cust:42|[]", List.of(r), Duration.ofMinutes(5));

        List<MemoryRecord> back = cache.getScope("cs|/t:halalive/cust:42|[]").orElseThrow();
        assertEquals(1, back.size());
        assertEquals(r.key(), back.get(0).key());
        assertEquals(r.space(), back.get(0).space());
        assertEquals(MemorySemanticType.RULE, back.get(0).meaning());
        assertEquals(MemoryScopeType.CUSTOMER, back.get(0).scope());
        assertEquals(MemoryStatus.ACTIVE, back.get(0).status());
        assertEquals(1000, back.get(0).confidenceK());
        assertTrue(redis.strings.containsKey("agentic:mem:scope:cs|/t:halalive/cust:42|[]"));
    }

    @Test
    void lockIsExclusiveUntilUnlocked() {
        assertTrue(cache.tryLock("900001", Duration.ofSeconds(3)));
        assertFalse(cache.tryLock("900001", Duration.ofSeconds(3)));
        cache.unlock("900001");
        assertTrue(cache.tryLock("900001", Duration.ofSeconds(3)));
    }

    @Test
    void invalidateDropsSnapshotOnly() {
        cache.putScope("k1", List.of(record()), Duration.ofMinutes(5));
        cache.appendTurn(1, new MemoryTurn(MemoryTurn.Role.USER, "x", 1), 4, Duration.ofMinutes(5));

        cache.invalidate("k1");
        assertTrue(cache.getScope("k1").isEmpty());
        assertTrue(cache.window(1).isPresent(), "窗口不受快照失效影响");
    }

    @Test
    void corruptWindowFallsBackToEmpty() {
        redis.hash.put("agentic:mem:win:7", Map.of("turns", "{not-json"));
        assertTrue(cache.window(7).isPresent());
        assertTrue(cache.window(7).orElseThrow().turns().isEmpty(), "脏缓存当空窗口");
    }

    @Test
    void ttlIsPassedThrough() {
        cache.appendTurn(5, new MemoryTurn(MemoryTurn.Role.USER, "x", 1), 4, Duration.ofMinutes(30));
        assertEquals(Duration.ofMinutes(30), redis.lastTtl);
    }

    private MemoryRecord record() {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.RULE)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(950)
                .status(MemoryStatus.ACTIVE)
                .key("rule_dietary_pork").value("不吃猪肉")
                .build();
    }

    /** 内存版 Redis：足够验证键名与序列化，不模拟过期。 */
    static final class FakeRedis implements RedisPort {
        final Map<String, Map<String, String>> hash = new ConcurrentHashMap<>();
        final Map<String, String> strings = new ConcurrentHashMap<>();
        volatile Duration lastTtl;

        @Override
        public Map<String, String> hgetAll(String key) {
            return new LinkedHashMap<>(hash.getOrDefault(key, Map.of()));
        }

        @Override
        public void hsetAll(String key, Map<String, String> fields, Duration ttl) {
            lastTtl = ttl;
            hash.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).putAll(fields);
        }

        @Override
        public String get(String key) {
            return strings.get(key);
        }

        @Override
        public void set(String key, String value, Duration ttl) {
            lastTtl = ttl;
            strings.put(key, value);
        }

        @Override
        public void delete(String key) {
            strings.remove(key);
            hash.remove(key);
        }

        @Override
        public boolean setIfAbsent(String key, String value, Duration ttl) {
            lastTtl = ttl;
            return strings.putIfAbsent(key, value) == null;
        }

        @Override
        public boolean expire(String key, Duration ttl) {
            lastTtl = ttl;
            return strings.containsKey(key) || hash.containsKey(key);
        }
    }
}
