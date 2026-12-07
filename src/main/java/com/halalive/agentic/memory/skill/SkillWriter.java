/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.skill;

/**
 * 技能落盘：把草稿写成可被 Agent 加载的技能文件。
 *
 * @author devon
 */
public interface SkillWriter {

    /**
     * @return 落盘后的绝对路径（或 URI）
     */
    String write(SkillDraft draft);
}
