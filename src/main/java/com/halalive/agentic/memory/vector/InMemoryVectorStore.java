/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存向量库：暴力余弦检索，O(n)。只用于测试与本地联调。
 *
 * <p>10 万条以内性能可接受；生产换 {@code QdrantVectorStore}，接口不变。</p>
 *
 * @author devon
 */
public final class InMemoryVectorStore implements VectorStore {

    private record Point(String space, String ref, float[] vector, Map<String, Object> payload) {
    }

    private final Map<String, Point> points = new ConcurrentHashMap<>();

    @Override
    public void upsert(String space, String ref, float[] vector, Map<String, Object> payload) {
        points.put(key(space, ref), new Point(space, ref, vector.clone(),
                payload == null ? Map.of() : Map.copyOf(payload)));
    }

    @Override
    public void delete(String space, String ref) {
        points.remove(key(space, ref));
    }

    @Override
    public List<Hit> search(String space, float[] vector, int k) {
        List<Hit> hits = new ArrayList<>();
        for (Point p : points.values()) {
            if (!p.space.equals(space)) {
                continue;
            }
            hits.add(new Hit(p.ref, cosine(vector, p.vector), p.payload));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return hits.size() <= k ? hits : new ArrayList<>(hits.subList(0, k));
    }

    @Override
    public long count(String space) {
        return points.values().stream().filter(p -> p.space.equals(space)).count();
    }

    public void clear() {
        points.clear();
    }

    private String key(String space, String ref) {
        return space + "|" + ref;
    }

    static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0;
        }
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0 || nb == 0) {
            return 0;
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
