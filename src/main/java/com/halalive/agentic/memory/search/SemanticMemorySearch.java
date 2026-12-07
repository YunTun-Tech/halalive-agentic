/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.search;

import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryStore;
import com.halalive.agentic.memory.vector.EmbeddingModel;
import com.halalive.agentic.memory.vector.VectorStore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 语义检索：文本 → 向量 → 近邻 → 回表校验 → 混合排序。
 *
 * <p>为什么必须回表：向量库里的点可能已过期、被撤销、跨空间，或索引滞后于 L3。
 * 只有 L3 的 ACTIVE 记录才算数。</p>
 *
 * <p>混合分（0–1）：</p>
 * <pre>
 * 0.60 × 余弦相似度
 * 0.25 × 重要度（importanceK/1000）
 * 0.15 × 新鲜度（1/(1+days/30)）
 * </pre>
 *
 * <p>低于 {@code minScore}（默认 0.35）直接丢弃，避免"什么都召回一点"。</p>
 *
 * @author devon
 */
public final class SemanticMemorySearch {

    private final EmbeddingModel embedding;
    private final VectorStore vectors;
    private final MemoryStore store;
    private final double minScore;

    public SemanticMemorySearch(EmbeddingModel embedding, VectorStore vectors, MemoryStore store) {
        this(embedding, vectors, store, 0.35);
    }

    public SemanticMemorySearch(EmbeddingModel embedding, VectorStore vectors, MemoryStore store, double minScore) {
        this.embedding = embedding;
        this.vectors = vectors;
        this.store = store;
        this.minScore = minScore;
    }

    /**
     * @param space 物理空间（同时用作向量库过滤条件）
     * @param path  当前作用域；只返回其祖先链上的记忆
     */
    public List<MemoryRecord> search(String space, ScopePath path, String text, int k) {
        if (text == null || text.isBlank() || k <= 0) {
            return List.of();
        }
        float[] q = embedding.embed(text);
        List<VectorStore.Hit> hits = vectors.search(space, q, Math.max(k * 3, 10));

        List<Scored> scored = new ArrayList<>();
        List<String> ancestors = path == null ? List.of() : path.ancestors();
        long now = System.currentTimeMillis();
        for (VectorStore.Hit hit : hits) {
            long id = asLong(hit.payload().get("id"));
            if (id <= 0) {
                continue;
            }
            Optional<MemoryRecord> maybe = store.findById(id);
            if (maybe.isEmpty()) {
                continue;
            }
            MemoryRecord r = maybe.get();
            if (!space.equals(r.space()) || r.status() != MemoryStatus.ACTIVE) {
                continue;
            }
            if (!ancestors.isEmpty() && !ancestors.contains(r.scopePath())) {
                continue;
            }
            double score = hybrid(hit.score(), r, now);
            if (score >= minScore) {
                scored.add(new Scored(r, score));
            }
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        List<MemoryRecord> out = new ArrayList<>();
        for (int i = 0; i < Math.min(k, scored.size()); i++) {
            out.add(scored.get(i).record());
        }
        return out;
    }

    double hybrid(double cosine, MemoryRecord r, long now) {
        double importance = r.importanceK() / 1000.0;
        double days = Math.max(0, now - r.updatedAt()) / 86_400_000.0;
        double recency = 1.0 / (1.0 + days / 30.0);
        return 0.60 * cosine + 0.25 * importance + 0.15 * recency;
    }

    private long asLong(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private record Scored(MemoryRecord record, double score) {
    }
}
