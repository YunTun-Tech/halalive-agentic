/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.enums.MemoryStorageType;
import com.halalive.agentic.memory.model.MemoryBundle;
import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryCache;
import com.halalive.agentic.memory.spi.MemoryGate;
import com.halalive.agentic.memory.spi.MemoryIndexer;
import com.halalive.agentic.memory.spi.MemoryStore;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 默认记忆管理器：取 / 记 / 撤 / 查 的编排层。
 *
 * <p>只做编排，不做存储细节：</p>
 * <ul>
 *   <li>取：缓存（L1）优先，未命中回落 L3；按 P0–P5 过滤、去过期、排序、限流。</li>
 *   <li>记：过闸门（{@link MemoryGate}）→ 判 ACCEPT / SUPERSEDE / REJECT → 写 L3 → 失效缓存 → 异步索引。</li>
 *   <li>撤：状态置 ARCHIVED（不物理删），失效缓存，删索引。</li>
 *   <li>查：后台检索，不走缓存、不进热路径。</li>
 * </ul>
 *
 * @author devon
 */
public final class DefaultMemoryManager implements MemoryManager {

    private static final Duration SCOPE_TTL = Duration.ofMinutes(5);

    private final MemoryStore store;
    private final MemoryCache cache;
    private final MemoryGate gate;
    private final MemoryAssembler assembler;
    private final MemoryIndexer indexer;
    private final MemoryExecutor io;
    private final long ioTimeoutMs;
    private final SemanticRetriever semanticRetriever;

    public DefaultMemoryManager(MemoryStore store, MemoryCache cache, MemoryGate gate) {
        this(store, cache, gate, new MemoryAssembler(), null);
    }

    public DefaultMemoryManager(MemoryStore store, MemoryCache cache, MemoryGate gate,
                                MemoryAssembler assembler, MemoryIndexer indexer) {
        this(store, cache, gate, assembler, indexer, MemoryExecutor.shared(), 800, null);
    }

    /**
     * @param io          记忆 IO 线程池；所有 store/cache/index 调用都跑在上面
     * @param ioTimeoutMs 单次 IO 超时；超时走降级（读返回空包，写返回 0）
     */
    public DefaultMemoryManager(MemoryStore store, MemoryCache cache, MemoryGate gate,
                                MemoryAssembler assembler, MemoryIndexer indexer,
                                MemoryExecutor io, long ioTimeoutMs) {
        this(store, cache, gate, assembler, indexer, io, ioTimeoutMs, null);
    }

    /**
     * @param semanticRetriever 语义召回器；为 null 时按关键词匹配（向后兼容）
     */
    public DefaultMemoryManager(MemoryStore store, MemoryCache cache, MemoryGate gate,
                                MemoryAssembler assembler, MemoryIndexer indexer,
                                MemoryExecutor io, long ioTimeoutMs,
                                SemanticRetriever semanticRetriever) {
        this.store = store;
        this.cache = cache;
        this.gate = gate;
        this.assembler = assembler;
        this.indexer = indexer;
        this.io = io == null ? MemoryExecutor.shared() : io;
        this.ioTimeoutMs = ioTimeoutMs <= 0 ? 800 : ioTimeoutMs;
        this.semanticRetriever = semanticRetriever;
    }

    // ------------------------------------------------------------------ 异步（DB/Redis 全在这条线程上）

    @Override
    public CompletableFuture<MemoryBundle> loadAsync(MemoryQuery query) {
        return io.submit(() -> load(query))
                .orTimeout(ioTimeoutMs, TimeUnit.MILLISECONDS)
                .exceptionally(this::degraded);
    }

    @Override
    public CompletableFuture<Long> rememberAsync(MemoryRecord candidate) {
        return io.submit(() -> remember(candidate))
                .orTimeout(ioTimeoutMs, TimeUnit.MILLISECONDS)
                .exceptionally(t -> 0L);
    }

    @Override
    public CompletableFuture<List<MemoryRecord>> searchAsync(String space, String text, int limit) {
        return io.submit(() -> search(space, text, limit))
                .orTimeout(ioTimeoutMs, TimeUnit.MILLISECONDS)
                .exceptionally(t -> List.of());
    }

    @Override
    public CompletableFuture<Void> revokeAsync(long id, String actor, String reason) {
        return io.<Void>submit(() -> {
                    revoke(id, actor, reason);
                    return null;
                })
                .orTimeout(ioTimeoutMs, TimeUnit.MILLISECONDS)
                .exceptionally(t -> (Void) null);
    }

    /** 读失败/超时：返回带降级标记的空包，调用方照常拼提示词（只是没有记忆）。 */
    private MemoryBundle degraded(Throwable t) {
        return MemoryBundle.builder().degraded(MemoryStorageType.RUNTIME).build();
    }

    // ------------------------------------------------------------------ 取

    @Override
    public MemoryBundle load(MemoryQuery q) {
        long t0 = System.currentTimeMillis();
        String space = q.space();
        // 键只含 (space, path)：meanings 在内存里过滤，避免同一作用域多份快照无法一次失效
        String cacheKey = space + "|" + q.path().value();

        List<MemoryRecord> candidates = cache.getScope(cacheKey).orElse(null);
        if (candidates == null) {
            List<MemoryRecord> hit = store.find(q.path(),
                    q.meanings().isEmpty() ? null : q.meanings(), Math.max(q.limit() * 3, 30));
            candidates = new ArrayList<>(hit);
            cache.putScope(cacheKey, candidates, SCOPE_TTL);
        }

        long now = q.now();
        List<MemoryRecord> semantic = retrieveSemantic(q);
        List<MemoryRecord> out = new ArrayList<>();
        for (MemoryRecord r : candidates) {
            if (!space.equals(r.space()) || r.status() != MemoryStatus.ACTIVE) {
                continue;
            }
            if (r.loadPolicy() == MemoryLoadPolicy.LAZY || r.loadPolicy() == MemoryLoadPolicy.NEVER) {
                continue;   // P4/P5 不进 prompt
            }
            if (r.validTo() > 0 && r.validTo() <= now) {
                continue;
            }
            if (!q.loadPolicies().isEmpty() && !q.loadPolicies().contains((int) r.loadPolicyCode())) {
                continue;
            }
            if (semantic == null && q.text() != null && !q.text().isBlank() && !matches(r, q.text())) {
                continue;   // 无向量库时按关键词过滤；有向量库则用语义结果
            }
            out.add(r);
        }
        if (semantic != null) {
            out.clear();
            out.addAll(semantic);
        }
        out.addAll(alwaysOn(candidates, space, q, out));

        out.sort(Comparator
                .comparingInt((MemoryRecord r) -> r.loadPolicyCode())
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -depth(r.scopePath())))
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -r.importanceK()))
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -r.confidenceK())));
        if (out.size() > q.limit()) {
            out = new ArrayList<>(out.subList(0, q.limit()));
        }

        if (!out.isEmpty()) {
            List<Long> ids = out.stream().map(MemoryRecord::id).filter(id -> id > 0).toList();
            if (!ids.isEmpty()) {
                store.touch(ids, now);
            }
        }
        return MemoryBundle.builder().records(out).elapsedMs(System.currentTimeMillis() - t0).build();
    }

    /** 文本检索时，P0/P1/P2（常驻）不参与关键词过滤，保证规则永不被检索词挤掉。 */
    private List<MemoryRecord> alwaysOn(List<MemoryRecord> candidates, String space, MemoryQuery q, List<MemoryRecord> already) {
        List<MemoryRecord> extra = new ArrayList<>();
        for (MemoryRecord r : candidates) {
            if (already.contains(r) || !space.equals(r.space()) || r.status() != MemoryStatus.ACTIVE) {
                continue;
            }
            if (r.loadPolicy().code() > MemoryLoadPolicy.ON_TASK_START.code()) {
                continue;
            }
            if (r.validTo() > 0 && r.validTo() <= q.now()) {
                continue;
            }
            extra.add(r);
        }
        return extra;
    }

    /** 语义召回失败不影响本轮：异常吞掉，回落到关键词。 */
    private List<MemoryRecord> retrieveSemantic(MemoryQuery q) {
        if (semanticRetriever == null || q.text() == null || q.text().isBlank()) {
            return null;
        }
        try {
            return semanticRetriever.retrieve(q, q.limit());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean matches(MemoryRecord r, String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return (r.key() != null && r.key().toLowerCase(Locale.ROOT).contains(t))
                || (r.value() != null && r.value().toLowerCase(Locale.ROOT).contains(t));
    }

    @Override
    public Optional<MemoryRecord> get(long id, ScopePath path) {
        return store.findById(id).filter(r -> r.status() == MemoryStatus.ACTIVE);
    }

    @Override
    public String render(MemoryBundle bundle, int charBudget) {
        return assembler.render(bundle.records(), charBudget).block();
    }

    // ------------------------------------------------------------------ 记

    @Override
    public long remember(MemoryRecord candidate) {
        MemoryRecord c = candidate.status() == MemoryStatus.ACTIVE
                ? candidate
                : candidate.toBuilder().status(MemoryStatus.ACTIVE).build();
        MemoryRecord existing = store
                .findByKey(c.space(), ScopePath.of(c.scopePath()), c.meaning(), c.key())
                .orElse(null);
        MemoryGate.Decision decision = gate.check(c, existing);
        if (decision != MemoryGate.Decision.ACCEPT && decision != MemoryGate.Decision.SUPERSEDE) {
            return 0;
        }
        long id;
        if (decision == MemoryGate.Decision.SUPERSEDE && existing != null) {
            store.updateStatus(existing.id(), MemoryStatus.UPDATED,
                    System.currentTimeMillis(), "memory-manager", "superseded by " + c.key());
            MemoryRecord next = c.toBuilder().version(existing.version() + 1).build();
            id = store.insert(next);
            if (indexer != null) {
                indexer.delete(existing.id());
                indexer.index(next);
            }
        } else {
            id = store.insert(c);
            if (indexer != null) {
                indexer.index(c);
            }
        }
        invalidateAll(c.space(), c.scopePath());
        return id;
    }

    @Override
    public long supersede(long oldId, MemoryRecord next) {
        MemoryRecord old = store.findById(oldId)
                .orElseThrow(() -> new IllegalArgumentException("memory not found: " + oldId));
        store.updateStatus(oldId, MemoryStatus.UPDATED, System.currentTimeMillis(),
                "memory-manager", "superseded by " + next.key());
        long id = store.insert(next.toBuilder().version(old.version() + 1).build());
        if (indexer != null) {
            indexer.delete(oldId);
            indexer.index(next);
        }
        invalidateAll(next.space(), next.scopePath());
        return id;
    }

    @Override
    public void revoke(long id, String actor, String reason) {
        store.findById(id).ifPresent(r -> {
            store.updateStatus(id, MemoryStatus.ARCHIVED, System.currentTimeMillis(), actor, reason);
            if (indexer != null) {
                indexer.delete(id);
            }
            invalidateAll(r.space(), r.scopePath());
        });
    }

    // ------------------------------------------------------------------ 查

    @Override
    public List<MemoryRecord> search(String space, String text, int limit) {
        List<MemoryRecord> all = store.find(ScopePath.root(), null, 1000);
        List<MemoryRecord> out = new ArrayList<>();
        for (MemoryRecord r : all) {
            if (!space.equals(r.space()) || r.status() != MemoryStatus.ACTIVE) {
                continue;
            }
            if (text != null && !text.isBlank() && !matches(r, text)) {
                continue;
            }
            out.add(r);
        }
        out.sort(Comparator.comparingInt((MemoryRecord r) -> -r.importanceK()));
        int n = limit <= 0 ? out.size() : Math.min(limit, out.size());
        return new ArrayList<>(out.subList(0, n));
    }

    // ------------------------------------------------------------------ 内部

    /** 失效当前路径及其全部祖先的缓存（读时按祖先链缓存，写时同链失效）。 */
    private void invalidateAll(String space, String scopePath) {
        for (String ancestor : ScopePath.of(scopePath).ancestors()) {
            cache.invalidate(space + "|" + ancestor);
        }
        if (cache instanceof com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache in) {
            in.invalidateSpace(space);
        }
    }

    private int depth(String scopePath) {
        if (scopePath == null || "/".equals(scopePath)) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < scopePath.length(); i++) {
            if (scopePath.charAt(i) == '/') {
                n++;
            }
        }
        return n;
    }
}
