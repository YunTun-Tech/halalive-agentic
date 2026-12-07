/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

/**
 * 一个业务智能体的记忆档案：框架层只认这份声明，不认具体业务。
 *
 * <p>新增业务智能体时，只需要在它自己的模块里声明一个 Profile，然后交给
 * {@link MemoryModules} 装配——不需要改记忆框架的任何代码。</p>
 *
 * <pre>
 * MemoryProfile.of("trade", 1)   // 外贸：独立空间、企业 1、预算 2600
 * MemoryProfile.of("cs", 1)      // 客服：独立空间、预算 2200
 * </pre>
 *
 * <p>空间（space）决定物理隔离：Redis 前缀、MySQL 分区、向量 collection、md 目录、规则词表。
 * 两个业务智能体共用一套框架，但记忆互不可见。</p>
 *
 * @param space                物理空间，见 MemorySpaces
 * @param tenantId             企业 ID；0 = 平台级
 * @param promptCharBudget     单轮注入提示词的记忆字数上限
 * @param sessionMaxTurns      会话窗口保留轮数（L1）
 * @param flushIntervalSeconds outbox 落库间隔（秒）
 * @param markdownRoot         L2 文档根目录；null = 默认 ~/.halalive/memory
 * @param skillRoot            技能根目录；null = 默认 ~/.halalive/memory/skills
 *
 * @author devon
 */
public record MemoryProfile(String space,
                            long tenantId,
                            int promptCharBudget,
                            int sessionMaxTurns,
                            int flushIntervalSeconds,
                            java.nio.file.Path markdownRoot,
                            java.nio.file.Path skillRoot) {

    public MemoryProfile {
        space = com.halalive.agentic.memory.model.MemorySpaces.normalize(space);
        if (promptCharBudget <= 0) {
            promptCharBudget = 2200;
        }
        if (sessionMaxTurns <= 0) {
            sessionMaxTurns = 12;
        }
        if (flushIntervalSeconds <= 0) {
            flushIntervalSeconds = 5;
        }
    }

    /** 常用默认：预算 2200、12 轮、5 秒刷。 */
    public static MemoryProfile of(String space, long tenantId) {
        return new MemoryProfile(space, tenantId, 2200, 12, 5, null, null);
    }

    public static MemoryProfile of(String space, long tenantId, int promptCharBudget) {
        return new MemoryProfile(space, tenantId, promptCharBudget, 12, 5, null, null);
    }

    public MemorySessionStrategyView sessionStrategy() {
        return new MemorySessionStrategyView(sessionMaxTurns);
    }

    /** 只读视图，避免 Profile 依赖 session 包。 */
    public record MemorySessionStrategyView(int maxMessages) {
    }
}
