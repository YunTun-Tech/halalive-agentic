package com.halalive.agentic.web.tool;

import com.halalive.agentic.capability.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 联网工具（web_fetch / web_search / web_search_read / deepseek_research）专用线程池。
 *
 * <p>为什么独立：这些工具阻塞在 HTTP / 浏览器调用上（单次可长达数十秒），之前直接走
 * {@link CompletableFuture#supplyAsync(Supplier)} = {@code ForkJoinPool.commonPool}，
 * 慢抓取会把公共池线程拖住，连带整个进程里其它并行任务排队。改用固定大小线程池 +
 * 有界队列：并发有上限（默认 8，可用 {@code -Dagentic.web.tool.threads=N} 调整），
 * 队列满时回退到调用线程执行（背压而非丢任务）。</p>
 */
public final class WebToolExecutors {

    private static final Logger log = LoggerFactory.getLogger(WebToolExecutors.class);
    private static final int THREADS = threadCount();
    private static final int QUEUE_CAPACITY = Math.max(16, THREADS * 8);

    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(
            THREADS, THREADS, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(QUEUE_CAPACITY),
            new NamedThreadFactory(),
            new ThreadPoolExecutor.CallerRunsPolicy());

    private WebToolExecutors() {
    }

    private static int threadCount() {
        String v = System.getProperty("agentic.web.tool.threads", System.getenv("AGENTIC_WEB_TOOL_THREADS"));
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(1, Math.min(64, Integer.parseInt(v.trim())));
            } catch (Exception ignored) {
            }
        }
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.max(4, Math.min(16, cores * 2));
    }

    /** 提交一个联网工具任务；队列满时在调用线程执行（背压）。 */
    public static <T> CompletableFuture<T> supply(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, POOL);
    }

    /** 供测试/诊断：池大小与当前活跃线程数。 */
    public static int poolSize() {
        return THREADS;
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "web-tool-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    }
}
