/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 向量化缓存：同一段文本只调一次模型（重建索引、重复写入时省调用与费用）。
 *
 * <p>LRU 上限默认 5000 条；线程安全（synchronized 访问顺序表）。
 * 缓存的是文本→向量，不区分空间：同一句话在任何空间向量相同。</p>
 *
 * @author devon
 */
public final class CachingEmbeddingModel implements EmbeddingModel {

    private final EmbeddingModel delegate;
    private final int maxEntries;
    private final Map<String, float[]> cache;
    private long hits;
    private long misses;

    public CachingEmbeddingModel(EmbeddingModel delegate) {
        this(delegate, 5000);
    }

    public CachingEmbeddingModel(EmbeddingModel delegate, int maxEntries) {
        this.delegate = delegate;
        this.maxEntries = Math.max(16, maxEntries);
        this.cache = new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
                return size() > CachingEmbeddingModel.this.maxEntries;
            }
        };
    }

    @Override
    public float[] embed(String text) {
        String key = text == null ? "" : text;
        synchronized (cache) {
            float[] hit = cache.get(key);
            if (hit != null) {
                hits++;
                return hit;
            }
            misses++;
        }
        float[] v = delegate.embed(key);
        synchronized (cache) {
            cache.put(key, v);
        }
        return v;
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        return texts.stream().map(this::embed).toList();
    }

    @Override
    public int dimension() {
        return delegate.dimension();
    }

    @Override
    public String modelId() {
        return delegate.modelId();
    }

    public long hits() {
        return hits;
    }

    public long misses() {
        return misses;
    }

    public int size() {
        synchronized (cache) {
            return cache.size();
        }
    }
}
