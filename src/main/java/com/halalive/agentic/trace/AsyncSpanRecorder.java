/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 异步 span 出口：业务线程只 offer（O(1)，不阻塞），后台单线程 drain 给 delegate。
 * 队列满则丢弃并计数；delegate 抛异常一律吞掉。close() 停止并尽量刷空。
 */
public final class AsyncSpanRecorder implements SpanRecorder, AutoCloseable {

    private final SpanRecorder delegate;
    private final BlockingQueue<TraceSpan> queue;
    private final Thread worker;
    private final AtomicLong recorded = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private volatile boolean running = true;

    public AsyncSpanRecorder(SpanRecorder delegate) {
        this(delegate, 1024);
    }

    public AsyncSpanRecorder(SpanRecorder delegate, int capacity) {
        this.delegate = delegate == null ? SpanRecorder.noop() : delegate;
        this.queue = new ArrayBlockingQueue<>(Math.max(16, capacity));
        this.worker = new Thread(this::drain, "agentic-span-export");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void record(TraceSpan span) {
        if (span == null || !running) {
            return;
        }
        if (!queue.offer(span)) {
            dropped.incrementAndGet();
        }
    }

    private void drain() {
        while (running || !queue.isEmpty()) {
            try {
                TraceSpan span = queue.poll(200, TimeUnit.MILLISECONDS);
                if (span != null) {
                    write(span);
                }
            } catch (InterruptedException e) {
                if (!running) {
                    break;
                }
            }
        }
        TraceSpan rest;
        while ((rest = queue.poll()) != null) {
            write(rest);
        }
    }

    private void write(TraceSpan span) {
        try {
            delegate.record(span);
            recorded.incrementAndGet();
        } catch (RuntimeException e) {
            failed.incrementAndGet();
        }
    }

    public long recorded() {
        return recorded.get();
    }

    public long dropped() {
        return dropped.get();
    }

    public long failed() {
        return failed.get();
    }

    @Override
    public void close() {
        if (!running) {
            return;
        }
        running = false;
        worker.interrupt();
        try {
            worker.join(3000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
