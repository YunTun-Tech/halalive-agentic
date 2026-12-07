/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.model.MemoryBundle;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.spi.MemoryReader;
import com.halalive.agentic.memory.spi.MemoryWriter;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 记忆管理器：对上层（Agent / Hook）只暴露四件事——取、记、撤、查。
 *
 * <p>取与记的语义见 {@link MemoryReader} / {@link MemoryWriter}；
 * 查是低频的运维与后台检索，不进每轮热路径。</p>
 *
 * @author devon
 */
public interface MemoryManager extends MemoryReader, MemoryWriter {

    /**
     * 跨作用域文本检索（后台/排查用），按重要度降序。
     *
     * @param space 物理空间
     * @param text  关键词（对 key/value 做 contains，大小写不敏感）；空则返回最近的记录
     * @param limit 上限
     */
    List<MemoryRecord> search(String space, String text, int limit);

    /**
     * 把记忆渲染成提示词片段（按意义分组、按预算截断，P0 不截）。
     *
     * @return 空记忆返回空串
     */
    String render(MemoryBundle bundle, int charBudget);

    // ---------------------------------------------------------------- 异步（所有 DB/Redis 交互）

    /**
     * 异步取记忆：在 memory-io 线程池执行，超时或异常返回降级空包（不抛给调用方）。
     *
     * @return 可 join（提示词组装前必须等）或 thenCompose（预取）
     */
    CompletableFuture<MemoryBundle> loadAsync(com.halalive.agentic.memory.model.MemoryQuery query);

    /**
     * 异步写记忆：在 memory-io 线程池执行，返回写入后的 id（0 = 被闸门拒绝）。
     */
    CompletableFuture<Long> rememberAsync(MemoryRecord candidate);

    /** 异步检索（后台/排查用）。 */
    CompletableFuture<List<MemoryRecord>> searchAsync(String space, String text, int limit);

    /** 异步撤销：状态置 ARCHIVED、清缓存、删索引。 */
    CompletableFuture<Void> revokeAsync(long id, String actor, String reason);
}
