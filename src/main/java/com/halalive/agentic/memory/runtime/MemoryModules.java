/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.extract.ExtractRuleSet;
import com.halalive.agentic.memory.extract.MemoryRuleSource;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.persist.MemoryOutbox;
import com.halalive.agentic.memory.persist.ScheduledMemoryFlusher;
import com.halalive.agentic.memory.skill.MarkdownSkillWriter;
import com.halalive.agentic.memory.search.SemanticMemorySearch;
import com.halalive.agentic.memory.skill.SkillWriter;
import com.halalive.agentic.memory.vector.EmbeddingModel;
import com.halalive.agentic.memory.vector.VectorMemoryIndexer;
import com.halalive.agentic.memory.vector.VectorStore;
import com.halalive.agentic.memory.spi.MemoryCache;
import com.halalive.agentic.memory.spi.MemoryDocumentStore;
import com.halalive.agentic.memory.spi.MemoryGate;
import com.halalive.agentic.memory.spi.MemoryIndexer;
import com.halalive.agentic.memory.spi.MemoryStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

/**
 * 记忆模块装配器：把 store / cache / gate / 抽取器 / outbox / bridge 按 {@link MemoryProfile} 装好。
 *
 * <p>业务智能体只做两件事：</p>
 * <pre>
 * MemoryModules mem = MemoryModules.create(
 *         MemoryProfile.of("trade", 1),
 *         mySqlStore, redisCache, new DefaultMemoryGate(), esIndexer, docStore);
 *
 * String block = mem.bridge().beforeTurn(session, userText);
 * </pre>
 *
 * <p>框架里不含任何业务的取数、话术、词表；词表是系统级记忆（GLOBAL/TENANT），
 * 由 {@link MemoryRuleSource} 读取。</p>
 *
 * @author devon
 */
public final class MemoryModules implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MemoryModules.class);

    private final MemoryProfile profile;
    private final MemoryStore store;
    private final MemoryCache cache;
    private final DefaultMemoryManager manager;
    private final MemoryOutbox outbox;
    private final ScheduledMemoryFlusher flusher;
    private final com.halalive.agentic.session.SessionMemoryBridge bridge;
    private final SemanticMemorySearch semanticSearch;

    private MemoryModules(MemoryProfile profile, MemoryStore store, MemoryCache cache,
                          DefaultMemoryManager manager, MemoryOutbox outbox,
                          ScheduledMemoryFlusher flusher,
                          com.halalive.agentic.session.SessionMemoryBridge bridge,
                          SemanticMemorySearch semanticSearch) {
        this.profile = profile;
        this.store = store;
        this.cache = cache;
        this.manager = manager;
        this.outbox = outbox;
        this.flusher = flusher;
        this.bridge = bridge;
        this.semanticSearch = semanticSearch;
    }

    /** 本地/测试：全内存 + 默认目录。 */
    public static MemoryModules inMemory(MemoryProfile profile) {
        return create(profile, new InMemoryMemoryStore(), new InMemoryMemoryCache(),
                new DefaultMemoryGate(), null, null);
    }

    /** 生产（带语义检索）：MySQL + Redis + 向量库 + 文档存储。 */
    public static MemoryModules createWithVectors(MemoryProfile profile, MemoryStore store, MemoryCache cache,
                                                  MemoryGate gate, MemoryDocumentStore documents,
                                                  EmbeddingModel embedding, VectorStore vectors) {
        VectorMemoryIndexer indexer = new VectorMemoryIndexer(embedding, vectors, store);
        SemanticMemorySearch semantic = new SemanticMemorySearch(embedding, vectors, store);
        return assemble(profile, store, cache, gate, indexer, documents, semantic);
    }

    /** 生产：传入 MySQL/Redis/ES/文档存储实现；补齐缺失的索引为 null 即可。 */
    public static MemoryModules create(MemoryProfile profile, MemoryStore store, MemoryCache cache,
                                       MemoryGate gate, MemoryIndexer indexer,
                                       MemoryDocumentStore documents) {
        return assemble(profile, store, cache, gate, indexer, documents, null);
    }

    private static MemoryModules assemble(MemoryProfile profile, MemoryStore store, MemoryCache cache,
                                          MemoryGate gate, MemoryIndexer indexer,
                                          MemoryDocumentStore documents, SemanticMemorySearch semantic) {
        MemoryOutbox outbox = new MemoryOutbox();
        DefaultMemoryManager manager = new DefaultMemoryManager(
                store, cache, gate, new MemoryAssembler(), indexer,
                MemoryExecutor.shared(), 800,
                semantic == null ? null : (q, limit) -> semantic.search(q.space(), q.path(), q.text(), limit));

        // 1) 出厂词表落到 GLOBAL 记忆（幂等）
        MemoryRuleSource.seed(profile.space(), store, ExtractRuleSet.defaults());

        // 2) 抽取器从系统级记忆读规则（TENANT 覆盖 GLOBAL）
        RuleExperienceExtractor extractor =
                RuleExperienceExtractor.fromMemory(profile.space(), store, profile.tenantId());

        // 3) 定时落库
        ScheduledMemoryFlusher flusher = new ScheduledMemoryFlusher(
                outbox, manager, documents, Duration.ofSeconds(profile.flushIntervalSeconds())).start();

        // 4) 会话桥 + 技能落盘
        SkillWriter skills = profile.skillRoot() == null
                ? new MarkdownSkillWriter()
                : new MarkdownSkillWriter(profile.skillRoot());
        com.halalive.agentic.session.SessionMemoryBridge bridge =
                new com.halalive.agentic.session.SessionMemoryBridge(
                        manager, extractor, outbox, flusher, profile.promptCharBudget(), skills);

        if (log.isDebugEnabled()) {
            java.nio.file.Path home = java.nio.file.Path.of(System.getProperty("user.home"));
            java.nio.file.Path memRoot = profile.markdownRoot() != null
                    ? profile.markdownRoot()
                    : home.resolve(".halalive").resolve("memory");
            java.nio.file.Path skillRoot = profile.skillRoot() != null
                    ? profile.skillRoot()
                    : home.resolve(".halalive").resolve("memory").resolve("skills");
            log.debug("[MEM] assembled space={} tenant={} store={} cache={} markdownRoot={} skillRoot={}",
                    profile.space(), profile.tenantId(), store.getClass().getSimpleName(),
                    cache.getClass().getSimpleName(), memRoot.toAbsolutePath().normalize(),
                    skillRoot.toAbsolutePath().normalize());
        }

        return new MemoryModules(profile, store, cache, manager, outbox, flusher, bridge, semantic);
    }

    /** 预热：把 P0 常驻记忆读进缓存，避免首轮冷启动慢。 */
    public void warmUp(com.halalive.agentic.memory.model.ScopePath path) {
        manager.load(com.halalive.agentic.memory.model.MemoryQuery.builder()
                .space(profile.space()).path(path).limit(50).build());
    }

    /** 系统词表整体替换（后台发布时调用）；发布后立刻热替换抽取器，无需重启。 */
    public long publishRules(ExtractRuleSet rules, com.halalive.agentic.memory.model.ScopePath scopePath, long tenantId) {
        long id = MemoryRuleSource.overwrite(profile.space(), store, scopePath, tenantId, rules);
        reloadRules();
        return id;
    }

    /** 重新从系统级记忆读规则并替换抽取器（GLOBAL/TENANT 变更后调用）。 */
    public void reloadRules() {
        bridge.reload(RuleExperienceExtractor.fromMemory(profile.space(), store, profile.tenantId()));
    }

    public MemoryProfile profile() {
        return profile;
    }

    public MemoryStore store() {
        return store;
    }

    public MemoryCache cache() {
        return cache;
    }

    public DefaultMemoryManager manager() {
        return manager;
    }

    public MemoryOutbox outbox() {
        return outbox;
    }

    public ScheduledMemoryFlusher flusher() {
        return flusher;
    }

    public com.halalive.agentic.session.SessionMemoryBridge bridge() {
        return bridge;
    }

    /** 语义检索（未配置向量库时返回空列表）。 */
    public List<com.halalive.agentic.memory.model.MemoryRecord> semanticSearch(
            com.halalive.agentic.memory.model.ScopePath path, String text, int k) {
        return semanticSearch == null
                ? List.of()
                : semanticSearch.search(profile.space(), path, text, k);
    }

    /** 便于排查：当前空间的常驻规则条数。 */
    public int alwaysOnCount() {
        return (int) manager.search(profile.space(), null, 500).stream()
                .filter(r -> r.loadPolicy() == MemoryLoadPolicy.ALWAYS)
                .count();
    }

    public List<String> describe() {
        return List.of(
                "space=" + profile.space(),
                "tenant=" + profile.tenantId(),
                "budget=" + profile.promptCharBudget(),
                "turns=" + profile.sessionMaxTurns(),
                "flush=" + profile.flushIntervalSeconds() + "s",
                "store=" + store.getClass().getSimpleName(),
                "cache=" + cache.getClass().getSimpleName());
    }

    @Override
    public void close() {
        flusher.close();
    }
}
