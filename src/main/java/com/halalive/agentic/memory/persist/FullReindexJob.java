/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.persist;

import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryIndexer;
import com.halalive.agentic.memory.spi.MemoryStore;

import java.util.ArrayList;
import java.util.List;

/**
 * 全量重建索引：按空间扫 L3 的全部 ACTIVE 记忆，分批重建 L4。
 *
 * <p>什么时候要跑：换 embedding 模型、换维度、向量库迁移、索引损坏、状态长期 FAILED。</p>
 *
 * <p>分批是为了不把内存打满；每批默认 200 条。返回统计，便于后台展示进度。</p>
 *
 * @author devon
 */
public final class FullReindexJob {

    /** 一次执行的结果。 */
    public record Report(String space, int scanned, int indexed, int failed, long elapsedMs) {
    }

    private final MemoryStore store;
    private final MemoryIndexer indexer;
    private final int batchSize;

    public FullReindexJob(MemoryStore store, MemoryIndexer indexer) {
        this(store, indexer, 200);
    }

    public FullReindexJob(MemoryStore store, MemoryIndexer indexer, int batchSize) {
        this.store = store;
        this.indexer = indexer;
        this.batchSize = Math.max(1, batchSize);
    }

    public Report run(String space) {
        long t0 = System.currentTimeMillis();
        int indexed = 0;
        int failed = 0;
        int scanned = 0;

        List<MemoryRecord> all = store.find(ScopePath.root(), null, Integer.MAX_VALUE);
        List<MemoryRecord> target = new ArrayList<>();
        for (MemoryRecord r : all) {
            if (space.equals(r.space()) && r.status() == MemoryStatus.ACTIVE) {
                target.add(r);
            }
        }
        scanned = target.size();

        for (int from = 0; from < target.size(); from += batchSize) {
            int to = Math.min(from + batchSize, target.size());
            for (MemoryRecord r : target.subList(from, to)) {
                try {
                    indexer.index(r);
                    if (indexer.state(r.id()) == MemoryIndexer.IndexState.INDEXED) {
                        indexed++;
                    } else {
                        failed++;
                    }
                } catch (RuntimeException e) {
                    failed++;
                }
            }
        }
        return new Report(space, scanned, indexed, failed, System.currentTimeMillis() - t0);
    }
}
