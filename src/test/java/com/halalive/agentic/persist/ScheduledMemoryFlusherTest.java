package com.halalive.agentic.persist;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.impl.file.MarkdownDocumentStore;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.persist.MemoryOutbox;
import com.halalive.agentic.memory.persist.ScheduledMemoryFlusher;
import com.halalive.agentic.memory.runtime.DefaultMemoryGate;
import com.halalive.agentic.memory.runtime.DefaultMemoryManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * outbox → 定时落库 + markdown 落盘。
 */
class ScheduledMemoryFlusherTest {

    @Test
    void flushPersistsToStoreAndMarkdown(@TempDir Path tmp) throws Exception {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        DefaultMemoryManager manager = new DefaultMemoryManager(
                store, new InMemoryMemoryCache(), new DefaultMemoryGate());
        MarkdownDocumentStore docs = new MarkdownDocumentStore(tmp);
        MemoryOutbox outbox = new MemoryOutbox();
        ScheduledMemoryFlusher flusher = new ScheduledMemoryFlusher(
                outbox, manager, docs, Duration.ofHours(1));

        outbox.enqueue(record());
        assertEquals(1, outbox.size());

        assertEquals(1, flusher.flushNow());
        assertEquals(1, store.size());
        assertEquals(1, outbox.flushedCount());
        assertTrue(outbox.isEmpty());

        Path md = tmp.resolve("cs/t-halalive/cust-42/rule/rule_dietary_pork.md");
        assertTrue(Files.exists(md), "markdown 应落盘: " + md);
        String text = Files.readString(md);
        assertTrue(text.contains("ref: cs:/t:halalive/cust:42#RULE#rule_dietary_pork"));
        assertTrue(text.contains("不吃猪肉"));
    }

    @Test
    void rejectedRecordIsRetriedNotPersisted(@TempDir Path tmp) {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        DefaultMemoryManager manager = new DefaultMemoryManager(
                store, new InMemoryMemoryCache(), new DefaultMemoryGate());
        MemoryOutbox outbox = new MemoryOutbox();
        ScheduledMemoryFlusher flusher = new ScheduledMemoryFlusher(
                outbox, manager, new MarkdownDocumentStore(tmp), Duration.ofHours(1));

        // INFERRED 写成 RULE → 闸门拒绝（REJECT_SOURCE）
        outbox.enqueue(record().toBuilder().source(MemorySourceType.INFERRED).build());

        assertEquals(0, flusher.flushNow());
        assertEquals(0, store.size());
        assertEquals(1, outbox.size(), "被拒记录回到队列，不静默丢弃");
        assertEquals(1, outbox.failedCount());
    }

    private MemoryRecord record() {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.RULE)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(950)
                .key("rule_dietary_pork").value("不吃猪肉（含猪油、明胶的也不要）")
                .evidence("session:900001")
                .build();
    }
}
