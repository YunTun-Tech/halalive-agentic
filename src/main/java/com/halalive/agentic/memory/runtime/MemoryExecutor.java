/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 记忆 IO 专用线程池：所有 Redis / MySQL / 向量库调用都在这里执行，调用方线程不碰网络。
 *
 * <p>为什么不共用 commonPool / Spring 默认线程池：</p>
 * <ul>
 *   <li>隔离：记忆 IO 变慢不能拖垮模型调用、工具执行；</li>
 *   <li>可观测：线程名统一 {@code memory-io-N}，堆栈和监控一眼能认；</li>
 *   <li>有界：队列 2000，拒绝时返回失败 Future（由上层降级），不会无限堆积 OOM。</li>
 * </ul>
 *
 * @author devon
 */
public final class MemoryExecutor implements AutoCloseable {

    private static final MemoryExecutor SHARED = new MemoryExecutor();

    private final ThreadPoolExecutor pool;

    public MemoryExecutor() {
        this(2, 8, 2000);
    }

    public MemoryExecutor(int core, int max, int queueSize) {
        this.pool = new ThreadPoolExecutor(core, max, 60, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueSize),
                r -> {
                    Thread t = new Thread(r, "memory-io-" + System.nanoTime() % 1000);
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    public static MemoryExecutor shared() {
        return SHARED;
    }

    /** 提交一个有返回值的 IO 任务；拒绝执行时返回已失败的 Future，由调用方降级。 */
    public <T> CompletableFuture<T> submit(Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            pool.execute(() -> {
                try {
                    future.complete(task.get());
                } catch (Throwable e) {
                    future.completeExceptionally(e);
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    /** 提交一个无返回值的 IO 任务（写路径用）。 */
    public void execute(Runnable task) {
        try {
            pool.execute(task);
        } catch (RejectedExecutionException ignored) {
            // 写路径由 outbox 兜底重试
        }
    }

    public int activeCount() {
        return pool.getActiveCount();
    }

    public int queueSize() {
        return pool.getQueue().size();
    }

    @Override
    public void close() {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(3, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
