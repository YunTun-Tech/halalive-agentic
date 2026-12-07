package com.halalive.agentic.vector;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.persist.FullReindexJob;
import com.halalive.agentic.memory.vector.CachingEmbeddingModel;
import com.halalive.agentic.memory.vector.EmbeddingModel;
import com.halalive.agentic.memory.vector.HashingEmbeddingModel;
import com.halalive.agentic.memory.vector.InMemoryVectorStore;
import com.halalive.agentic.memory.vector.QdrantVectorStore;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 向量基础设施：Qdrant 协议映射、embedding 缓存、全量重建。
 */
class VectorInfraTest {

    // ---------------------------------------------------------------- Qdrant

    @Test
    void qdrantProtocolMappingIsCorrect() throws IOException {
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + path + " " + body);

            String resp;
            if (path.endsWith("/points/search")) {
                resp = "{\"result\":[{\"id\":\"p1\",\"score\":0.91,"
                        + "\"payload\":{\"id\":42,\"key\":\"rule_dietary_pork\",\"importanceK\":900}}]}";
            } else if (path.endsWith("/points/count")) {
                resp = "{\"result\":{\"count\":2}}";
            } else {
                resp = "{\"result\":true}";
            }
            byte[] out = resp.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            QdrantVectorStore qdrant = new QdrantVectorStore(
                    "http://127.0.0.1:" + server.getAddress().getPort(), null, "mem", 4,
                    java.time.Duration.ofSeconds(3));

            qdrant.upsert("cs", "cs:/t:halalive/cust:42#RULE#rule_dietary_pork",
                    new float[]{1, 0, 0, 0}, Map.of("id", 42L, "key", "rule_dietary_pork"));

            String upsert = requests.stream().filter(r -> r.contains("/points ")).findFirst().orElseThrow();
            assertTrue(upsert.contains("/collections/mem_cs/points"), "每空间一个 collection");
            assertTrue(upsert.contains("\"id\":42"), "payload 带业务 id，供回表");
            String create = requests.stream()
                    .filter(r -> r.startsWith("PUT /collections/mem_cs "))
                    .findFirst().orElseThrow();
            assertTrue(create.contains("\"size\":4"), "首次写入先建集合，维度来自模型");

            List<?> hits = qdrant.search("cs", new float[]{1, 0, 0, 0}, 5);
            assertEquals(1, hits.size());
            var hit = (com.halalive.agentic.memory.vector.VectorStore.Hit) hits.get(0);
            assertEquals(0.91, hit.score(), 1e-6);
            assertEquals(42L, hit.payload().get("id"));

            assertEquals(2L, qdrant.count("cs"));

            qdrant.delete("cs", "cs:/t:halalive/cust:42#RULE#rule_dietary_pork");
            assertTrue(requests.stream().anyMatch(r -> r.contains("/points/delete")), "撤销要真删点");

            // 第二次 upsert 不应再建集合
            long puts = requests.stream().filter(r -> r.startsWith("PUT /collections/mem_cs ")).count();
            qdrant.upsert("cs", "cs:/x#FACT#k", new float[]{0, 1, 0, 0}, Map.of("id", 1L));
            assertEquals(puts, requests.stream().filter(r -> r.startsWith("PUT /collections/mem_cs ")).count());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void pointIdIsStableForSameRef() {
        String a = QdrantVectorStore.pointId("cs:/a#RULE#k");
        String b = QdrantVectorStore.pointId("cs:/a#RULE#k");
        String c = QdrantVectorStore.pointId("cs:/a#RULE#k2");
        assertEquals(a, b);
        assertTrue(!a.equals(c));
        assertEquals(36, a.length(), "UUID 字符串");
    }

    // ---------------------------------------------------------------- 缓存

    @Test
    void embeddingCacheAvoidsDuplicateModelCalls() {
        AtomicInteger calls = new AtomicInteger();
        EmbeddingModel counting = new EmbeddingModel() {
            private final HashingEmbeddingModel delegate = new HashingEmbeddingModel();

            @Override
            public float[] embed(String text) {
                calls.incrementAndGet();
                return delegate.embed(text);
            }

            @Override
            public int dimension() {
                return delegate.dimension();
            }

            @Override
            public String modelId() {
                return delegate.modelId();
            }
        };
        CachingEmbeddingModel cached = new CachingEmbeddingModel(counting, 128);

        float[] first = cached.embed("不吃猪肉");
        float[] second = cached.embed("不吃猪肉");
        cached.embed("总部在迪拜");

        assertEquals(2, calls.get(), "同一文本只调一次模型");
        assertEquals(1.0, java.util.Arrays.equals(first, second) ? 1.0 : 0.0);
        assertEquals(2, cached.size());
        assertEquals(1, cached.hits());
    }

    // ---------------------------------------------------------------- 重建

    @Test
    void fullReindexRebuildsActiveRecordsOnly() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        InMemoryVectorStore vectors = new InMemoryVectorStore();
        HashingEmbeddingModel embedding = new HashingEmbeddingModel();
        var indexer = new com.halalive.agentic.memory.vector.VectorMemoryIndexer(embedding, vectors, store);

        seed(store, "cs", "rule_dietary_pork", "不吃猪肉", MemoryStatus.ACTIVE);
        seed(store, "cs", "fact_hq_city", "总部在迪拜", MemoryStatus.ACTIVE);
        seed(store, "cs", "pref_channel", "首选 WhatsApp", MemoryStatus.ACTIVE);
        seed(store, "cs", "pref_old", "已废弃偏好", MemoryStatus.UPDATED);
        seed(store, "trade", "fact_moq", "起订量 5000", MemoryStatus.ACTIVE);

        FullReindexJob.Report report = new FullReindexJob(store, indexer, 2).run("cs");

        assertEquals(3, report.scanned(), "只扫 ACTIVE");
        assertEquals(3, report.indexed());
        assertEquals(0, report.failed());
        assertEquals(3L, vectors.count("cs"));
        assertEquals(0L, vectors.count("trade"), "按空间重建，不越界");
    }

    private void seed(InMemoryMemoryStore store, String space, String key, String value, MemoryStatus status) {
        store.insert(MemoryRecord.builder()
                .space(space).tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.FACT)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(900).importanceK(800)
                .status(status)
                .key(key).value(value)
                .build());
    }
}
