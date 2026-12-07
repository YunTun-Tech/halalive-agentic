package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.impl.jdbc.JdbcMemoryStore;
import com.halalive.agentic.memory.impl.redis.RedisMemoryCache;
import com.halalive.agentic.memory.impl.redis.RedisPort;
import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实适配器组合：MySQL(JDBC) 落库 + Redis 缓存，经 MemoryModules 装配后可用。
 */
class MemoryModulesWithRealAdaptersTest {

    private JdbcMemoryStore store;
    private FakeRedis redis;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:mod" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE tb_agent_memory (
                        id BIGINT PRIMARY KEY,
                        space_code VARCHAR(32) NOT NULL DEFAULT 'default',
                        tenant_id BIGINT NOT NULL DEFAULT 0,
                        scope_code TINYINT NOT NULL,
                        scope_ref_id BIGINT NOT NULL DEFAULT 0,
                        scope_path VARCHAR(255) NOT NULL DEFAULT '',
                        meaning_code TINYINT NOT NULL,
                        lifecycle_code TINYINT NOT NULL,
                        storage_code TINYINT NOT NULL,
                        load_policy TINYINT NOT NULL,
                        source_code TINYINT NOT NULL,
                        confidence_k SMALLINT NOT NULL DEFAULT 800,
                        importance_k SMALLINT NOT NULL DEFAULT 600,
                        status_code TINYINT NOT NULL,
                        version INT NOT NULL DEFAULT 1,
                        valid_from BIGINT NOT NULL DEFAULT 0,
                        valid_to BIGINT NOT NULL DEFAULT 0,
                        memory_key VARCHAR(64) NOT NULL,
                        value_text CLOB,
                        lang VARCHAR(16) DEFAULT '',
                        evidence VARCHAR(255) DEFAULT '',
                        created_at BIGINT NOT NULL DEFAULT 0,
                        updated_at BIGINT NOT NULL DEFAULT 0,
                        hit_count INT NOT NULL DEFAULT 0,
                        UNIQUE (space_code, scope_path, memory_key, meaning_code, version)
                    )
                    """);
        }
        store = new JdbcMemoryStore(ds);
        redis = new FakeRedis();
    }

    @Test
    void modulesWriteThroughJdbcAndReadThroughRedisCache() {
        MemoryModules modules = MemoryModules.create(
                MemoryProfile.of("cs", 1), store, new RedisMemoryCache(redis),
                new DefaultMemoryGate(), null, null);

        long id = modules.manager().remember(record());
        assertTrue(id > 0);
        assertEquals("不吃猪肉", store.findById(id).orElseThrow().value(), "先落 L3");

        var query = MemoryQuery.builder().space("cs").path(ScopePath.of("/t:halalive/cust:42")).build();
        assertEquals(1, modules.manager().load(query).records().size());

        // 第二次读应命中 Redis 快照，而不是重新查库
        int before = redis.gets;
        modules.manager().load(query);
        assertTrue(redis.strings.keySet().stream().anyMatch(k -> k.startsWith("agentic:mem:scope:")),
                "快照写进 Redis");
        assertTrue(redis.gets > before, "第二次读命中缓存");

        // 写入后必须失效缓存，否则读到旧快照
        modules.manager().remember(record().toBuilder()
                .key("rule_no_alcohol").value("不喝酒").build());
        assertEquals(2, modules.manager().load(query).records().size(),
                "remember 后缓存已失效，能看到新记录");
    }

    @Test
    void rulesAreSeededIntoJdbcStore() {
        MemoryModules.create(MemoryProfile.of("cs", 1), store,
                new RedisMemoryCache(redis), new DefaultMemoryGate(), null, null);

        var global = store.find(ScopePath.of("/g:halalive"),
                java.util.List.of(MemorySemanticType.PROCEDURE.code()), 10);
        assertEquals(1, global.size());
        assertEquals("sys_extract_rules", global.get(0).key());
    }

    private MemoryRecord record() {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.RULE)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(950)
                .key("rule_dietary_pork").value("不吃猪肉")
                .build();
    }

    /** 最小 Redis：只统计读次数，验证缓存真的被用。 */
    static final class FakeRedis implements RedisPort {
        final Map<String, Map<String, String>> hash = new ConcurrentHashMap<>();
        final Map<String, String> strings = new ConcurrentHashMap<>();
        volatile int gets;

        @Override
        public Map<String, String> hgetAll(String key) {
            return new LinkedHashMap<>(hash.getOrDefault(key, Map.of()));
        }

        @Override
        public void hsetAll(String key, Map<String, String> fields, Duration ttl) {
            hash.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).putAll(fields);
        }

        @Override
        public String get(String key) {
            gets++;
            return strings.get(key);
        }

        @Override
        public void set(String key, String value, Duration ttl) {
            strings.put(key, value);
        }

        @Override
        public void delete(String key) {
            strings.remove(key);
            hash.remove(key);
        }

        @Override
        public boolean setIfAbsent(String key, String value, Duration ttl) {
            return strings.putIfAbsent(key, value) == null;
        }

        @Override
        public boolean expire(String key, Duration ttl) {
            return strings.containsKey(key) || hash.containsKey(key);
        }
    }
}
