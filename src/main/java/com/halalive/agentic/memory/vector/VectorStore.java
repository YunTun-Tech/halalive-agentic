/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import java.util.List;
import java.util.Map;

/**
 * 向量存储：只负责「按向量找近邻」，不做业务过滤。
 *
 * <p>实现可以是 Qdrant / Milvus / pgvector / Elasticsearch dense_vector，也可以是内存暴力检索。
 * 契约要点：</p>
 * <ul>
 *   <li>按 space 隔离（collection 或 payload filter 二选一，实现自己定）；</li>
 *   <li>写入是幂等的（同一 ref 覆盖）；</li>
 *   <li>删除必须真实删除，不留脏点（否则语义检索会返回已撤销记忆）。</li>
 * </ul>
 *
 * @author devon
 */
public interface VectorStore {

    /** 一个命中：引用 + 相似度 + 载体。 */
    record Hit(String ref, double score, Map<String, Object> payload) {
    }

    void upsert(String space, String ref, float[] vector, Map<String, Object> payload);

    void delete(String space, String ref);

    /** @param k 返回条数上限；实现可再按 space 过滤 */
    List<Hit> search(String space, float[] vector, int k);

    /** 该空间当前点数（诊断用）。 */
    long count(String space);

    default void health() {
    }
}
