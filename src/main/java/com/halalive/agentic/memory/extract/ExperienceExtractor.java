/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.halalive.agentic.memory.model.MemoryTurn;

import java.util.List;

/**
 * 经验抽取：把一段会话变成候选记忆。
 *
 * <p>实现两类：规则版（{@link RuleExperienceExtractor}，零依赖、可解释）与 LLM 版
 * （二期，输出同样的 {@link MemoryCandidate}，由闸门统一把关）。</p>
 *
 * @author devon
 */
public interface ExperienceExtractor {

    /**
     * @param space 物理空间
     * @param turns 会话轮次（按时间升序）
     * @return 候选记忆，按抽取顺序；空表示没有可提炼内容
     */
    List<MemoryCandidate> extract(String space, List<MemoryTurn> turns);
}
