package com.halalive.agentic.runtime;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.enums.MemoryStorageType;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryBundle;
import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.runtime.DefaultMemoryGate;
import com.halalive.agentic.memory.runtime.DefaultMemoryManager;
import com.halalive.agentic.memory.runtime.MemoryExecutor;
import com.halalive.agentic.memory.spi.MemoryStore;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 所有 DB/Redis 交互必须落在 memory-io 线程；慢库走降级，不把异常抛给调用方。
 */
class AsyncMemoryManagerTest {

    @Test
    void readsRunOnMemoryIoThread() {
        AtomicReference<String> thread = new AtomicReference<>();
        MemoryStore store = new DelegatingStore(new InMemoryMemoryStore()) {
            @Override
            public List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit) {
                thread.set(Thread.currentThread().getName());
                return super.find(path, meanings, limit);
            }
        };
        try (MemoryExecutor io = new MemoryExecutor(1, 1, 16)) {
            DefaultMemoryManager manager = new DefaultMemoryManager(
                    store, new InMemoryMemoryCache(), new DefaultMemoryGate(),
                    null, null, io, 800);

            manager.loadAsync(MemoryQuery.builder().space("cs").build()).join();
            assertTrue(thread.get().startsWith("memory-io-"), "应在专用 IO 线程执行，实际=" + thread.get());
        }
    }

    @Test
    void slowStoreFallsBackToDegradedEmptyBundle() {
        MemoryStore slow = new DelegatingStore(new InMemoryMemoryStore()) {
            @Override
            public List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }
        };
        try (MemoryExecutor io = new MemoryExecutor(1, 1, 16)) {
            DefaultMemoryManager manager = new DefaultMemoryManager(
                    slow, new InMemoryMemoryCache(), new DefaultMemoryGate(),
                    null, null, io, 50);

            MemoryBundle bundle = manager.loadAsync(MemoryQuery.builder().space("cs").build()).join();
            assertTrue(bundle.records().isEmpty());
            assertTrue(bundle.degradedTiers().contains((int) MemoryStorageType.RUNTIME.code()),
                    "超时应标记降级，而不是抛异常");
        }
    }

    @Test
    void writesAreAsyncAndPersistBeforeFutureCompletes() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        try (MemoryExecutor io = new MemoryExecutor(1, 1, 16)) {
            DefaultMemoryManager manager = new DefaultMemoryManager(
                    store, new InMemoryMemoryCache(), new DefaultMemoryGate(),
                    null, null, io, 800);

            Long id = manager.rememberAsync(record()).join();
            assertTrue(id > 0);
            assertEquals(1, store.size());
            assertEquals(MemoryStatus.ACTIVE, store.findById(id).orElseThrow().status());
        }
    }

    @Test
    void searchAndRevokeAreAsync() {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        try (MemoryExecutor io = new MemoryExecutor(1, 1, 16)) {
            DefaultMemoryManager manager = new DefaultMemoryManager(
                    store, new InMemoryMemoryCache(), new DefaultMemoryGate(),
                    null, null, io, 800);

            long id = manager.rememberAsync(record()).join();
            assertEquals(1, manager.searchAsync("cs", "猪肉", 10).join().size());

            manager.revokeAsync(id, "devon", "客户要求删除").join();
            assertEquals(0, manager.searchAsync("cs", "猪肉", 10).join().size());
        }
    }

    private MemoryRecord record() {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.RULE)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(950)
                .key("rule_dietary_pork").value("不吃猪肉")
                .build();
    }

    /** 透明代理：只覆写需要观测/拖慢的方法。 */
    private static class DelegatingStore implements MemoryStore {
        private final MemoryStore delegate;

        DelegatingStore(MemoryStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<MemoryRecord> findById(long id) {
            return delegate.findById(id);
        }

        @Override
        public List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit) {
            return delegate.find(path, meanings, limit);
        }

        @Override
        public long insert(MemoryRecord record) {
            return delegate.insert(record);
        }

        @Override
        public boolean update(MemoryRecord record, int expectedVersion) {
            return delegate.update(record, expectedVersion);
        }

        @Override
        public int touch(Collection<Long> ids, long at) {
            return delegate.touch(ids, at);
        }

        @Override
        public int updateStatus(long id, MemoryStatus status, long at, String actor, String reason) {
            return delegate.updateStatus(id, status, at, actor, reason);
        }
    }
}
