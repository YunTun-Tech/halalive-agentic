/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryStore;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 从<b>系统级记忆</b>读抽取规则：GLOBAL（平台词表）→ TENANT（企业词表）覆盖。
 *
 * <p>归属关系：</p>
 * <pre>
 * GLOBAL  /g:halalive       平台维护的行业词表：禁忌、语言、渠道、常用表达
 * TENANT  /g:halalive/t:1   企业自己的口径：自家禁用词、认证表述边界
 * </pre>
 *
 * <p>规则本身是一条 PROCEDURE 记忆（key = {@code sys_extract_rules}），value 是规则 JSON。
 * 它的加载策略是 {@code NEVER}（P5）：规则给程序读，<b>不进提示词</b>，避免 JSON 被当正文注入。
 * 这样它天然带版本、来源、审计、可撤销——后台改词表就是写一条新版本，不用发版。</p>
 *
 * <p>classpath 的 {@code extract-rules.json} 降级为「出厂种子 + 离线兜底」，
 * 不再是一等公民。</p>
 *
 * @author devon
 */
public final class MemoryRuleSource {

    /** 规则记忆的稳定 key。 */
    public static final String KEY = "sys_extract_rules";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String GLOBAL_PATH = "/g:halalive";

    private MemoryRuleSource() {
    }

    /**
     * @param space    物理空间（规则按空间隔离：客服与外贸可以各有一套词表）
     * @param tenantId 企业 ID；0 表示只看全局
     * @return 记忆里的规则集；没有则 empty（调用方回落出厂种子）
     */
    public static Optional<ExtractRuleSet> load(String space, MemoryStore store, long tenantId) {
        Optional<MemoryRecord> tenant = latest(store, space, ScopePath.of(GLOBAL_PATH + "/t:" + tenantId));
        Optional<MemoryRecord> global = latest(store, space, ScopePath.of(GLOBAL_PATH));

        Optional<MemoryRecord> winner = tenant.isPresent() ? tenant : global;
        return winner.map(r -> ExtractRuleSet.load(new ByteArrayInputStream(
                r.value().getBytes(StandardCharsets.UTF_8))));
    }

    /** 把出厂规则写成一条 GLOBAL 记忆（已存在则跳过），保证开局就有系统级词表。 */
    public static long seed(String space, MemoryStore store, ExtractRuleSet defaults) {
        return seed(space, store, defaults, ScopePath.of(GLOBAL_PATH), 0L);
    }

    public static long seed(String space, MemoryStore store, ExtractRuleSet defaults,
                            ScopePath scopePath, long tenantId) {
        if (latest(store, space, scopePath).isPresent()) {
            return 0;
        }
        String json = toJson(defaults);
        MemoryRecord record = MemoryRecord.builder()
                .space(space)
                .tenantId(tenantId)
                .scope(scopePath.depth() == 1
                        ? com.halalive.agentic.memory.enums.MemoryScopeType.GLOBAL
                        : com.halalive.agentic.memory.enums.MemoryScopeType.TENANT)
                .scopeRefId(tenantId)
                .scopePath(scopePath)
                .meaning(MemorySemanticType.PROCEDURE)
                .lifecycle(com.halalive.agentic.memory.enums.MemoryLifecycleType.PERSISTENT)
                .loadPolicy(com.halalive.agentic.memory.enums.MemoryLoadPolicy.NEVER)
                .source(com.halalive.agentic.memory.enums.MemorySourceType.VERIFIED)
                .confidenceK(1000).importanceK(950)
                .status(com.halalive.agentic.memory.enums.MemoryStatus.ACTIVE)
                .version(1)
                .key(KEY)
                .value(json)
                .evidence("seed:extract-rules.json")
                .build();
        return store.insert(record);
    }

    /** 覆盖写：后台改词表时用（新版本落库，旧版本由管理器置 UPDATED）。 */
    public static long overwrite(String space, MemoryStore store, ScopePath scopePath,
                                 long tenantId, ExtractRuleSet rules) {
        List<MemoryRecord> existing = store.find(scopePath, List.of(MemorySemanticType.PROCEDURE.code()), 20);
        int version = existing.stream().mapToInt(MemoryRecord::version).max().orElse(0);
        MemoryRecord record = MemoryRecord.builder()
                .space(space).tenantId(tenantId)
                .scope(scopePath.depth() == 1
                        ? com.halalive.agentic.memory.enums.MemoryScopeType.GLOBAL
                        : com.halalive.agentic.memory.enums.MemoryScopeType.TENANT)
                .scopeRefId(tenantId)
                .scopePath(scopePath)
                .meaning(MemorySemanticType.PROCEDURE)
                .lifecycle(com.halalive.agentic.memory.enums.MemoryLifecycleType.PERSISTENT)
                .loadPolicy(com.halalive.agentic.memory.enums.MemoryLoadPolicy.NEVER)
                .source(com.halalive.agentic.memory.enums.MemorySourceType.VERIFIED)
                .confidenceK(1000).importanceK(950)
                .status(com.halalive.agentic.memory.enums.MemoryStatus.ACTIVE)
                .version(version + 1)
                .key(KEY).value(toJson(rules))
                .evidence("admin:extract-rules")
                .build();
        for (MemoryRecord old : existing) {
            store.updateStatus(old.id(), com.halalive.agentic.memory.enums.MemoryStatus.UPDATED,
                    System.currentTimeMillis(), "admin", "superseded extract rules");
        }
        return store.insert(record);
    }

    /** 解析规则：记忆优先，没有则回落到出厂种子。 */
    public static ExtractRuleSet resolve(String space, MemoryStore store, long tenantId) {
        return load(space, store, tenantId).orElseGet(ExtractRuleSet::defaults);
    }

    /** 同一份规则可能在不同空间各有一套（客服词表 vs 外贸词表），必须按空间取。 */
    private static Optional<MemoryRecord> latest(MemoryStore store, String space, ScopePath path) {
        return store.find(path, List.of(MemorySemanticType.PROCEDURE.code()), 50).stream()
                .filter(r -> KEY.equals(r.key()))
                .filter(r -> space.equals(r.space()))
                .max(Comparator.comparingInt(MemoryRecord::version));
    }

    private static String toJson(ExtractRuleSet set) {
        try {
            ExtractRuleSet.Root root = new ExtractRuleSet.Root();
            root.rules = new java.util.ArrayList<>(set.rules());
            return MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("serialize extract rules failed", e);
        }
    }
}
