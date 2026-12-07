package com.halalive.agentic.memory.impl.jdbc;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JDBC 存储：前缀查询、乐观锁、命中累加、状态过滤（H2 MySQL 模式）。
 */
class JdbcMemoryStoreTest {

    private JdbcMemoryStore store;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:mem" + System.nanoTime() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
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
    }

    @Test
    void findsByAncestorPrefixAndMeaning() {
        long customerRule = store.insert(record("rule_dietary_pork", MemorySemanticType.RULE,
                "/t:halalive/cust:42"));
        store.insert(record("fact_hq_city", MemorySemanticType.FACT, "/t:halalive/cust:42"));
        store.insert(record("pref_lang", MemorySemanticType.PREFERENCE, "/t:halalive"));

        List<MemoryRecord> all = store.find(ScopePath.of("/t:halalive/cust:42"), null, 50);
        assertEquals(3, all.size(), "祖先链上的都可见");

        List<MemoryRecord> rules = store.find(ScopePath.of("/t:halalive/cust:42"),
                List.of(MemorySemanticType.RULE.code()), 50);
        assertEquals(1, rules.size());
        assertEquals(customerRule, rules.get(0).id());
        assertEquals("rule_dietary_pork", rules.get(0).key());
    }

    @Test
    void optimisticLockRejectsStaleVersion() {
        long id = store.insert(record("rule_x", MemorySemanticType.RULE, "/t:halalive/cust:42"));
        MemoryRecord current = store.findById(id).orElseThrow();

        MemoryRecord v2 = current.toBuilder().value("新值").version(2).build();
        assertTrue(store.update(v2, 1));
        assertFalse(store.update(v2, 1), "旧版本号必须失败");
        assertEquals("新值", store.findById(id).orElseThrow().value());
    }

    @Test
    void touchIncrementsHitCount() {
        long id = store.insert(record("fact_y", MemorySemanticType.FACT, "/t:halalive/cust:42"));
        assertEquals(1, store.touch(List.of(id), System.currentTimeMillis()));
        assertEquals(1, store.findById(id).orElseThrow().hitCount());
    }

    @Test
    void nonActiveRecordsAreHiddenFromFind() {
        long id = store.insert(record("rule_z", MemorySemanticType.RULE, "/t:halalive/cust:42"));
        assertEquals(1, store.find(ScopePath.of("/t:halalive/cust:42"), null, 10).size());

        store.updateStatus(id, MemoryStatus.UPDATED, System.currentTimeMillis(), "t", "superseded");
        assertTrue(store.find(ScopePath.of("/t:halalive/cust:42"), null, 10).isEmpty());
        assertEquals(MemoryStatus.UPDATED, store.findById(id).orElseThrow().status());
    }

    @Test
    void worksWithMemoryManagerEndToEnd() {
        var manager = new com.halalive.agentic.memory.runtime.DefaultMemoryManager(
                store, new com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache(),
                new com.halalive.agentic.memory.runtime.DefaultMemoryGate());

        long id = manager.remember(record("rule_dietary_pork", MemorySemanticType.RULE,
                "/t:halalive/cust:42"));
        assertTrue(id > 0);
        var bundle = manager.load(com.halalive.agentic.memory.model.MemoryQuery.builder()
                .space("cs").path(ScopePath.of("/t:halalive/cust:42")).build());
        assertEquals(1, bundle.records().size());
        assertTrue(manager.render(bundle, 500).contains("不吃猪肉"));
    }

    private MemoryRecord record(String key, MemorySemanticType meaning, String path) {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(path.contains("cust:") ? MemoryScopeType.CUSTOMER : MemoryScopeType.TENANT)
                .scopeRefId(42)
                .scopePath(ScopePath.of(path))
                .meaning(meaning)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(900)
                .status(MemoryStatus.ACTIVE)
                .key(key).value("不吃猪肉")
                .build();
    }
}
