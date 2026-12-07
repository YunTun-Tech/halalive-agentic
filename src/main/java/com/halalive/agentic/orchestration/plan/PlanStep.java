/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

/**
 * 计划中的一步：做什么、期望产出什么。
 *
 * @param id          步骤序号（"1"、"2"…），仅用于日志与去重
 * @param description 可执行的自然语言指令（要具体，不要"处理一下"）
 * @param expected    期望产出（用于判断这一步是否真的完成）
 *
 * @author devon
 */
public record PlanStep(String id, String description, String expected) {

    public PlanStep(String id, String description) {
        this(id, description, "");
    }
}
