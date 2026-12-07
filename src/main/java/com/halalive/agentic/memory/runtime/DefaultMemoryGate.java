/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.spi.MemoryGate;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 默认写入闸门：决定一条候选记忆能不能落库、要不要覆盖旧版本。
 *
 * <p>三条判据，按顺序：</p>
 * <ol>
 *   <li><b>来源合法性</b>：每种意义允许的认知来源不同（AI 推测不能写成事实/规则/流程）。</li>
 *   <li><b>阈值</b>：置信度 ≥ 600、重要度 ≥ 400，低于此不落库（宁缺毋滥）。</li>
 *   <li><b>冲突</b>：已存在同 key 的 ACTIVE 记录时，只有更高可信的来源（EXPLICIT/VERIFIED）
 *       且置信度 ≥ 800 才能覆盖，否则判为冲突拒绝。</li>
 * </ol>
 *
 * @author devon
 */
public final class DefaultMemoryGate implements MemoryGate {

    /** 每种意义允许的来源。 */
    private static final Map<MemorySemanticType, Set<MemorySourceType>> ALLOWED = Map.of(
            MemorySemanticType.FACT, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.OBSERVED, MemorySourceType.VERIFIED),
            MemorySemanticType.EPISODE, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.OBSERVED),
            MemorySemanticType.RELATION, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.OBSERVED, MemorySourceType.DERIVED),
            MemorySemanticType.PREFERENCE, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.OBSERVED, MemorySourceType.DERIVED, MemorySourceType.INFERRED),
            MemorySemanticType.GOAL, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.DERIVED),
            MemorySemanticType.PLAN, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.DERIVED),
            MemorySemanticType.PROCEDURE, EnumSet.of(MemorySourceType.VERIFIED),
            MemorySemanticType.RULE, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.VERIFIED),
            MemorySemanticType.REFLECTION, EnumSet.of(MemorySourceType.INFERRED, MemorySourceType.DERIVED),
            MemorySemanticType.DECISION, EnumSet.of(MemorySourceType.EXPLICIT, MemorySourceType.DERIVED, MemorySourceType.VERIFIED)
    );

    private final int minConfidenceK;
    private final int minImportanceK;
    private final int supersedeConfidenceK;

    public DefaultMemoryGate() {
        this(600, 400, 800);
    }

    public DefaultMemoryGate(int minConfidenceK, int minImportanceK, int supersedeConfidenceK) {
        this.minConfidenceK = minConfidenceK;
        this.minImportanceK = minImportanceK;
        this.supersedeConfidenceK = supersedeConfidenceK;
    }

    @Override
    public Decision check(MemoryRecord candidate, MemoryRecord existing) {
        MemorySemanticType meaning = candidate.meaning();
        MemorySourceType source = candidate.source();

        Set<MemorySourceType> allowed = ALLOWED.get(meaning);
        if (allowed == null || !allowed.contains(source)) {
            return Decision.REJECT_SOURCE;
        }
        if (meaning == MemorySemanticType.PROCEDURE && source != MemorySourceType.VERIFIED) {
            return Decision.REJECT_READONLY;
        }
        if (candidate.confidenceK() < minConfidenceK || candidate.importanceK() < minImportanceK) {
            return Decision.REJECT_THRESHOLD;
        }
        if (candidate.key() == null || candidate.key().isBlank()) {
            return Decision.REJECT_KEY;
        }
        if (existing == null) {
            return Decision.ACCEPT;
        }
        boolean trusted = source == MemorySourceType.EXPLICIT || source == MemorySourceType.VERIFIED;
        if (trusted && candidate.confidenceK() >= supersedeConfidenceK) {
            return Decision.SUPERSEDE;
        }
        return Decision.REJECT_CONFLICT;
    }
}
