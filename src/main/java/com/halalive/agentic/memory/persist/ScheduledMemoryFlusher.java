/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.persist;

import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryRef;
import com.halalive.agentic.memory.runtime.MemoryManager;
import com.halalive.agentic.memory.spi.MemoryDocumentStore;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 定时落库：把 outbox 里的记忆批量写进 L3（经管理器过闸门），同时写一份 markdown 到 L2。
 *
 * <p>节奏默认 5 秒；会话结束时调用 {@link #flushNow()} 立即刷出。
 * 单条失败不影响其余，失败项重新入队等下一轮。</p>
 *
 * @author devon
 */
public final class ScheduledMemoryFlusher implements AutoCloseable {

    private final MemoryOutbox outbox;
    private final MemoryManager manager;
    private final MemoryDocumentStore documents;
    private final Duration interval;
    private final ScheduledExecutorService scheduler;

    public ScheduledMemoryFlusher(MemoryOutbox outbox, MemoryManager manager,
                                  MemoryDocumentStore documents, Duration interval) {
        this.outbox = outbox;
        this.manager = manager;
        this.documents = documents;
        this.interval = interval;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "memory-flusher");
            t.setDaemon(true);
            return t;
        });
    }

    public ScheduledMemoryFlusher start() {
        long ms = Math.max(200, interval.toMillis());
        scheduler.scheduleWithFixedDelay(this::flushQuietly, ms, ms, TimeUnit.MILLISECONDS);
        return this;
    }

    /** 同步刷一轮，返回成功条数。 */
    public int flushNow() {
        List<MemoryRecord> batch = outbox.drain();
        int ok = 0;
        List<MemoryRecord> retry = new ArrayList<>();
        for (MemoryRecord r : batch) {
            try {
                long id = manager.rememberAsync(r).join();
                if (id <= 0) {
                    retry.add(r);
                    outbox.countFailed();
                    continue;
                }
                if (documents != null) {
                    writeMarkdown(r);
                }
                ok++;
                outbox.countFlushed(1);
            } catch (RuntimeException e) {
                retry.add(r);
                outbox.countFailed();
            }
        }
        retry.forEach(outbox::enqueue);
        return ok;
    }

    private void flushQuietly() {
        try {
            flushNow();
        } catch (RuntimeException ignored) {
            // 定时线程不向外抛，失败项已在 outbox 中等待重试
        }
    }

    private void writeMarkdown(MemoryRecord r) {
        String path = mdPath(r);
        documents.put(path, render(r).getBytes(StandardCharsets.UTF_8), "text/markdown");
    }

    /** &lt;space&gt;/&lt;scope 路径&gt;/&lt;meaning&gt;/&lt;key&gt;.md */
    static String mdPath(MemoryRecord r) {
        String scope = r.scopePath() == null ? "" : r.scopePath();
        while (scope.startsWith("/")) {
            scope = scope.substring(1);
        }
        scope = scope.replace(':', '-');
        String meaning = r.meaning().name().toLowerCase(Locale.ROOT);
        return r.space() + "/" + scope + "/" + meaning + "/" + r.key() + ".md";
    }

    private String render(MemoryRecord r) {
        return "---\n"
                + "ref: " + MemoryRef.of(r).format() + "\n"
                + "space: " + r.space() + "\n"
                + "meaning: " + r.meaning().name() + "\n"
                + "lifecycle: " + r.lifecycle().name() + "\n"
                + "source: " + r.source().name() + "\n"
                + "confidence: " + (r.confidenceK() / 1000.0) + "\n"
                + "importance: " + (r.importanceK() / 1000.0) + "\n"
                + "version: " + r.version() + "\n"
                + "---\n\n"
                + "# " + r.key() + "\n\n"
                + r.value() + "\n";
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        flushNow();
    }
}
