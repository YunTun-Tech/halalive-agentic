/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import java.util.Locale;

/**
 * 离线哈希向量化（character n-gram feature hashing）。
 *
 * <p>用途：单元测试、无网络环境、本地回放。<b>不承担生产语义检索</b>——
 * 它能识别字面相近（"猪肉/不吃猪肉/猪油"），但不懂同义改写。</p>
 *
 * <p>确定性：同一文本永远得到同一向量，方便断言与缓存。</p>
 *
 * @author devon
 */
public final class HashingEmbeddingModel implements EmbeddingModel {

    private final int dimension;
    private final int ngram;

    public HashingEmbeddingModel() {
        this(256, 2);
    }

    public HashingEmbeddingModel(int dimension, int ngram) {
        this.dimension = dimension <= 0 ? 256 : dimension;
        this.ngram = ngram <= 0 ? 2 : ngram;
    }

    @Override
    public float[] embed(String text) {
        float[] v = new float[dimension];
        if (text == null || text.isBlank()) {
            return v;
        }
        String s = normalize(text);
        for (int n = 1; n <= ngram; n++) {
            for (int i = 0; i + n <= s.length(); i++) {
                int h = hash(s.substring(i, i + n));
                int idx = Math.floorMod(h, dimension);
                v[idx] += (h & 1) == 0 ? 1f : -1f;
            }
        }
        return l2(v);
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public String modelId() {
        return "hash-ngram" + ngram + "-" + dimension;
    }

    private String normalize(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(c)) {
                sb.append(c);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private int hash(String s) {
        int h = 0x811c9dc5;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x01000193;
        }
        return h;
    }

    private float[] l2(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += x * x;
        }
        if (sum == 0) {
            return v;
        }
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < v.length; i++) {
            v[i] /= norm;
        }
        return v;
    }
}
