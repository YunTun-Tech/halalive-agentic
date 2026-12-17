/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** 异步明细出口：业务线程只 offer；队列满丢弃计数；delegate 异常吞掉；close 刷空。 */
public final class AsyncDetailRecorder implements DetailRecorder, AutoCloseable {

    private final DetailRecorder delegate;
    private final BlockingQueue<TraceDetail> queue;
    private final Thread worker;
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private volatile boolean running = true;

    public AsyncDetailRecorder(DetailRecorder delegate) {
        this(delegate, 512);
    }

    public AsyncDetailRecorder(DetailRecorder delegate, int capacity) {
        this.delegate = delegate == null ? DetailRecorder.noop() : delegate;
        this.queue = new ArrayBlockingQueue<>(Math.max(16, capacity));
        this.worker = new Thread(this::drain, "agentic-detail-export");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void record(TraceDetail detail) {
        if (detail == null || !running) {
            return;
        }
        if (!queue.offer(detail)) {
            dropped.incrementAndGet();
        }
    }

    private void drain() {
        while (running || !queue.isEmpty()) {
            try {
                TraceDetail d = queue.poll(200, TimeUnit.MILLISECONDS);
                if (d != null) {
                    write(d);
                }
            } catch (InterruptedException e) {
                if (!running) {
                    break;
                }
            }
        }
        TraceDetail rest;
        while ((rest = queue.poll()) != null) {
            write(rest);
        }
    }

    private void write(TraceDetail d) {
        try {
            delegate.record(d);
        } catch (RuntimeException e) {
            failed.incrementAndGet();
        }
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
