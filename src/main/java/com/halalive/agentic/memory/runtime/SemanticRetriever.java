/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.model.MemoryRecord;

import java.util.List;

/**
 * 语义召回钩子：{@code MemoryQuery.text} 非空时由它接管，替代关键词 contains。
 *
 * <p>实现通常是 {@code SemanticMemorySearch}；没有配置向量库时保持 null，
 * 管理器回落到关键字匹配，行为不变。</p>
 *
 * @author devon
 */
@FunctionalInterface
public interface SemanticRetriever {
    List<MemoryRecord> retrieve(MemoryQuery query, int limit);
}
