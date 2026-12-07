/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import java.util.List;

/**
 * 一个计划：目标 + 有序步骤。
 *
 * <p>Plan-and-Execute 与 ReAct 的区别：先把路径想清楚再执行，
 * 好处是可以给用户看、可以人审、可以并行/重排；代价是首次规划多了 token。</p>
 *
 * @author devon
 */
public record Plan(String goal, List<PlanStep> steps) {

    public Plan {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }

    public boolean isEmpty() {
        return steps.isEmpty();
    }
}
