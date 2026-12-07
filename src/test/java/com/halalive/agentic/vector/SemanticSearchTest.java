package com.halalive.agentic.vector;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.search.SemanticMemorySearch;
import com.halalive.agentic.memory.spi.MemoryIndexer;
import com.halalive.agentic.memory.vector.HashingEmbeddingModel;
import com.halalive.agentic.memory.vector.InMemoryVectorStore;
import com.halalive.agentic.memory.vector.VectorMemoryIndexer;
import com.halalive.agentic.memory.vector.VectorStore;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量化 → 向量存储 → 语义检索：召回顺序、空间隔离、撤销后不可召回、可重建。
 */
class SemanticSearchTest {

    private final InMemoryMemoryStore store = new InMemoryMemoryStore();
    private final InMemoryVectorStore vectors = new InMemoryVectorStore();
    private final HashingEmbeddingModel embedding = new HashingEmbeddingModel();
    private final VectorMemoryIndexer indexer = new VectorMemoryIndexer(embedding, vectors, store);
    private final SemanticMemorySearch search = new SemanticMemorySearch(embedding, vectors, store, 0.30);

    private static final ScopePath PATH = ScopePath.of("/t:halalive/cust:42");

    @Test
    void semanticQueryRanksRelatedMemoryFirst() {
        MemoryRecord pork = seed("cs", "rule_dietary_pork", "不吃猪肉（含猪油、明胶的也不要）",
                MemorySemanticType.RULE);
        MemoryRecord hq = seed("cs", "fact_hq_city", "总部在迪拜", MemorySemanticType.FACT);
        MemoryRecord channel = seed("cs", "pref_channel", "首选 WhatsApp 沟通", MemorySemanticType.PREFERENCE);
        List.of(pork, hq, channel).forEach(r -> indexer.index(store.findById(r.id()).orElseThrow()));

        assertEquals(3L, vectors.count("cs"));
        List<MemoryRecord> hits = search.search("cs", PATH, "客户不吃猪肉", 3);

        assertFalse(hits.isEmpty());
        assertEquals("rule_dietary_pork", hits.get(0).key(), "语义最相关排第一");

        List<MemoryRecord> dubai = search.search("cs", PATH, "迪拜", 3);
        assertEquals("fact_hq_city", dubai.get(0).key());
    }

    @Test
    void revokedMemoryIsNotRetrievable() {
        MemoryRecord pork = seed("cs", "rule_dietary_pork", "不吃猪肉", MemorySemanticType.RULE);
        indexer.index(store.findById(pork.id()).orElseThrow());
        assertFalse(search.search("cs", PATH, "猪肉", 5).isEmpty());

        store.updateStatus(pork.id(), MemoryStatus.UPDATED, System.currentTimeMillis(), "devon", "superseded");
        assertTrue(search.search("cs", PATH, "猪肉", 5).isEmpty(), "非 ACTIVE 不召回（向量仍有脏点也应回表过滤）");
    }

    @Test
    void spaceIsolationHolds() {
        MemoryRecord trade = seed("trade", "fact_moq", "起订量 5000", MemorySemanticType.FACT);
        indexer.index(store.findById(trade.id()).orElseThrow());

        assertTrue(search.search("cs", PATH, "起订量", 5).isEmpty());
        assertEquals(1, search.search("trade", PATH, "起订量", 5).size());
    }

    @Test
    void indexCanBeRebuilt() {
        MemoryRecord hq = seed("cs", "fact_hq_city", "总部在迪拜", MemorySemanticType.FACT);
        indexer.index(store.findById(hq.id()).orElseThrow());
        assertEquals(MemoryIndexer.IndexState.INDEXED, indexer.state(hq.id()));

        vectors.clear();
        assertEquals(0L, vectors.count("cs"));
        assertTrue(search.search("cs", PATH, "迪拜", 5).isEmpty());

        indexer.rebuild(List.of(hq.id()));
        assertEquals(1L, vectors.count("cs"), "可全量重建，索引不是真源");
        assertEquals("fact_hq_city", search.search("cs", PATH, "迪拜", 5).get(0).key());
    }

    @Test
    void embeddingIsDeterministicAndNormalized() {
        float[] a = embedding.embed("不吃猪肉");
        float[] b = embedding.embed("不吃猪肉");
        assertEquals(a.length, b.length);
        double norm = 0;
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i], b[i]);
            norm += a[i] * a[i];
        }
        assertEquals(1.0, Math.sqrt(norm), 1e-5, "L2 归一化，余弦=点积");
        assertEquals(256, embedding.dimension());
        assertEquals("hash-ngram2-256", embedding.modelId());
    }

    @Test
    void vectorStoreUpsertIsIdempotent() {
        float[] v = embedding.embed("x");
        vectors.upsert("cs", "cs:/a#FACT#k", v, java.util.Map.of("id", 1));
        vectors.upsert("cs", "cs:/a#FACT#k", v, java.util.Map.of("id", 1));
        assertEquals(1L, vectors.count("cs"));

        VectorStore.Hit hit = vectors.search("cs", v, 1).get(0);
        assertEquals("cs:/a#FACT#k", hit.ref());
        assertEquals(1.0, hit.score(), 1e-5);
    }

    private MemoryRecord seed(String space, String key, String value, MemorySemanticType meaning) {
        long id = store.insert(MemoryRecord.builder()
                .space(space).tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(PATH)
                .meaning(meaning)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(900)
                .status(MemoryStatus.ACTIVE)
                .key(key).value(value)
                .build());
        return store.findById(id).orElseThrow();
    }
}
