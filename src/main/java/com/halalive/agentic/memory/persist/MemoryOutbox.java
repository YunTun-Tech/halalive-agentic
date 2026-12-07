/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.persist;

import com.halalive.agentic.memory.model.MemoryRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 写穿缓冲（outbox）：Agent 每轮的写入先入队，由定时器批量落库 + 落 md。
 *
 * <p>为什么不让 Agent 直接写库：</p>
 * <ul>
 *   <li>热路径不阻塞——模型回复不该等 MySQL；</li>
 *   <li>失败可重试——落库失败留在队列里，下一轮再试；</li>
 *   <li>可审计——一批写入一条日志，便于对账。</li>
 * </ul>
 *
 * <p>注意：进程崩溃会丢队列内未刷出的记录；需要强一致时把 enqueue 换成同步写。</p>
 *
 * @author devon
 */
public final class MemoryOutbox {

    private final Queue<MemoryRecord> queue = new ConcurrentLinkedQueue<>();
    private final AtomicLong enqueued = new AtomicLong();
    private final AtomicLong flushed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    public void enqueue(MemoryRecord record) {
        if (record != null) {
            queue.offer(record);
            enqueued.incrementAndGet();
        }
    }

    /** 取走当前全部待写（不清空的失败项由调用方重新入队）。 */
    public List<MemoryRecord> drain() {
        List<MemoryRecord> out = new ArrayList<>();
        MemoryRecord r;
        while ((r = queue.poll()) != null) {
            out.add(r);
        }
        return out;
    }

    public int size() {
        return queue.size();
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public long enqueuedCount() {
        return enqueued.get();
    }

    public long flushedCount() {
        return flushed.get();
    }

    public long failedCount() {
        return failed.get();
    }

    void countFlushed(int n) {
        flushed.addAndGet(n);
    }

    void countFailed() {
        failed.incrementAndGet();
    }
}
