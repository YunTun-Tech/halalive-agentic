/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryRef;
import com.halalive.agentic.memory.spi.MemoryIndexer;
import com.halalive.agentic.memory.spi.MemoryStore;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 把 L3 的记忆写进向量库（L4）。索引是派生数据，随时可全量重建。
 *
 * <p>写入的文本 = key + " " + value（key 提供稳定语义标签，value 提供内容）。
 * payload 带上 id / key / meaning / scopePath / importance，便于检索后回表校验。</p>
 *
 * <p>失败处理：向量库不可用时状态置 FAILED，但<b>不影响</b>记忆落库——
 * L3 是唯一真源，索引只是加速。</p>
 *
 * @author devon
 */
public final class VectorMemoryIndexer implements MemoryIndexer {

    private final EmbeddingModel embedding;
    private final VectorStore vectors;
    private final MemoryStore store;
    private final Map<Long, IndexState> states = new ConcurrentHashMap<>();
    private final Map<Long, String[]> locations = new ConcurrentHashMap<>();

    public VectorMemoryIndexer(EmbeddingModel embedding, VectorStore vectors) {
        this(embedding, vectors, null);
    }

    public VectorMemoryIndexer(EmbeddingModel embedding, VectorStore vectors, MemoryStore store) {
        this.embedding = embedding;
        this.vectors = vectors;
        this.store = store;
    }

    @Override
    public void index(MemoryRecord record) {
        try {
            float[] v = embedding.embed(text(record));
            String ref = MemoryRef.of(record).format();
            vectors.upsert(record.space(), ref, v, payload(record));
            locations.put(record.id(), new String[]{record.space(), ref});
            states.put(record.id(), IndexState.INDEXED);
        } catch (RuntimeException e) {
            states.put(record.id(), IndexState.FAILED);
        }
    }

    @Override
    public void delete(long id) {
        String[] loc = locations.remove(id);
        if (loc != null) {
            vectors.delete(loc[0], loc[1]);
        }
        states.put(id, IndexState.NONE);
    }

    @Override
    public void rebuild(List<Long> ids) {
        if (store == null) {
            ids.forEach(id -> states.put(id, IndexState.PENDING));
            return;
        }
        for (Long id : ids) {
            states.put(id, IndexState.PENDING);
            Optional<MemoryRecord> r = store.findById(id);
            r.ifPresent(this::index);
        }
    }

    @Override
    public IndexState state(long id) {
        return states.getOrDefault(id, IndexState.NONE);
    }

    /** 索引文本：key 与 value 都参与，key 权重靠重复一次提升。 */
    static String text(MemoryRecord r) {
        String key = r.key() == null ? "" : r.key().replace('_', ' ');
        return key + " " + key + " " + (r.value() == null ? "" : r.value());
    }

    private Map<String, Object> payload(MemoryRecord r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id());
        m.put("key", r.key());
        m.put("meaning", r.meaningCode());
        m.put("scopePath", r.scopePath());
        m.put("importanceK", (int) r.importanceK());
        m.put("updatedAt", r.updatedAt());
        return m;
    }

    public Map<Long, IndexState> states() {
        return new HashMap<>(states);
    }
}
