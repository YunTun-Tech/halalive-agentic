/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.skill;

import java.util.List;

/**
 * 待创建的技能草稿（由经验记忆提炼，尚未落盘）。
 *
 * @param name        技能名（小写连字符，如 customer-dd）
 * @param description 一句话说明（≤60 字）
 * @param whenToUse   触发条件（"当…时使用"）
 * @param steps       步骤（可执行、可验证）
 * @param refs        来源记忆引用（MemoryRef 字符串），用于追溯
 *
 * @author devon
 */
public record SkillDraft(String name,
                         String description,
                         String whenToUse,
                         List<String> steps,
                         List<String> refs) {
}
