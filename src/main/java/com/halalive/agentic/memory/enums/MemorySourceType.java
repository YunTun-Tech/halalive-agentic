/*
 * Copyright 2023-2026 halalive.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.halalive.agentic.memory.enums;

/**
 * 认知来源（Dimension 2 的伴随维度）。决定默认置信度，以及"能写成哪类 Meaning"。
 *
 * <p>核心约束：AI 推测（INFERRED）不能写成 FACT / RULE / GOAL / PLAN / DECISION；
 * 不能因为 AI 生成了一条记忆，就把它当成事实。</p>
 *
 * @author devon
 */
public enum MemorySourceType implements MemoryCode {

    /** 用户或客户明确陈述（原话）。最高可信，可写任意类型。 */
    EXPLICIT(1, 950, "用户/客户明确陈述"),

    /** 系统实际观察到：工具回执、页面行为、订单记录。 */
    OBSERVED(2, 900, "系统观察到（工具回执/行为）"),

    /** 由多条事实推导（例如复购 → 采购周期）。 */
    DERIVED(3, 750, "由多条事实推导"),

    /** AI 推测：只能写 PREFERENCE / REFLECTION，且低于阈值不落库。 */
    INFERRED(4, 550, "AI 推测（不可当事实）"),

    /** 人工或可靠来源核实（人工客服确认、官方文件）。 */
    VERIFIED(5, 1000, "人工或可靠来源核实");

    private final int code;
    private final int defaultConfidenceK;   // 千分制 0..1000
    private final String cn;

    MemorySourceType(int code, int defaultConfidenceK, String cn) {
        this.code = code;
        this.defaultConfidenceK = defaultConfidenceK;
        this.cn = cn;
    }

    @Override
    public int code() {
        return code;
    }

    public int defaultConfidenceK() {
        return defaultConfidenceK;
    }

    public double defaultConfidence() {
        return defaultConfidenceK / 1000.0;
    }

    public String cn() {
        return cn;
    }
}
