/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import java.util.List;

/**
 * 规划器：把目标拆成步骤。
 *
 * <p>输入里带 {@code observations}，是为了支持「失败后重规划」——
 * 已经发生了什么必须让规划器看见，否则它会重复同样的死路。</p>
 *
 * @author devon
 */
public interface Planner {

    Plan plan(String goal, List<String> observations);
}
