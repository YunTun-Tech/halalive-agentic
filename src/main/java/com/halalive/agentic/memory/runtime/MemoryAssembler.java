/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.model.MemoryRecord;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把记忆渲染成提示词块。
 *
 * <p>格式稳定、可缓存、可 diff：</p>
 * <pre>
 * ## 记忆
 * ### 硬约束
 * - 不吃猪肉
 * ### 事实
 * - 总部在迪拜
 * </pre>
 *
 * <p>预算规则：P0（ALWAYS）永远注入，不受预算限制；其余按重要度从高到低填充，
 * 放不下就丢弃（dropped 里能查）。单条超过 300 字截断并加省略号。</p>
 *
 * @author devon
 */
public final class MemoryAssembler {

    /** 渲染结果：块文本 + 实际保留/丢弃的记录，便于审计。 */
    public record Result(String block, List<MemoryRecord> kept, List<MemoryRecord> dropped, int chars) {
    }

    /** 意义分组顺序：硬约束最前，情景最后（越靠前越不该被裁掉）。 */
    private static final List<MemorySemanticType> ORDER = List.of(
            MemorySemanticType.RULE, MemorySemanticType.PROCEDURE, MemorySemanticType.DECISION,
            MemorySemanticType.GOAL, MemorySemanticType.PLAN, MemorySemanticType.FACT,
            MemorySemanticType.RELATION, MemorySemanticType.PREFERENCE,
            MemorySemanticType.REFLECTION, MemorySemanticType.EPISODE);

    private static final Map<MemorySemanticType, String> TITLES = Map.of(
            MemorySemanticType.RULE, "硬约束",
            MemorySemanticType.PROCEDURE, "流程",
            MemorySemanticType.DECISION, "已有决定",
            MemorySemanticType.GOAL, "目标",
            MemorySemanticType.PLAN, "计划",
            MemorySemanticType.FACT, "事实",
            MemorySemanticType.RELATION, "关系",
            MemorySemanticType.PREFERENCE, "偏好",
            MemorySemanticType.REFLECTION, "经验",
            MemorySemanticType.EPISODE, "经过");

    private static final int MAX_LINE = 300;

    public Result render(List<MemoryRecord> records, int charBudget) {
        if (records == null || records.isEmpty()) {
            return new Result("", List.of(), List.of(), 0);
        }
        List<MemoryRecord> sorted = new ArrayList<>(records);
        sorted.sort(Comparator
                .comparingInt((MemoryRecord r) -> r.loadPolicy() == MemoryLoadPolicy.ALWAYS ? 0 : 1)
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -r.importanceK()))
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -r.confidenceK())));

        Map<MemorySemanticType, List<MemoryRecord>> grouped = new LinkedHashMap<>();
        for (MemorySemanticType t : ORDER) {
            grouped.put(t, new ArrayList<>());
        }

        int used = 0;
        List<MemoryRecord> kept = new ArrayList<>();
        List<MemoryRecord> dropped = new ArrayList<>();
        for (MemoryRecord r : sorted) {
            String line = "- " + clip(r.value()) + "\n";
            boolean always = r.loadPolicy() == MemoryLoadPolicy.ALWAYS;
            if (!always && used + line.length() > charBudget) {
                dropped.add(r);
                continue;
            }
            grouped.getOrDefault(r.meaning(), grouped.get(MemorySemanticType.FACT)).add(r);
            used += line.length();
            kept.add(r);
        }
        if (kept.isEmpty()) {
            return new Result("", kept, dropped, 0);
        }

        StringBuilder sb = new StringBuilder("## 记忆\n");
        for (Map.Entry<MemorySemanticType, List<MemoryRecord>> e : grouped.entrySet()) {
            if (e.getValue().isEmpty()) {
                continue;
            }
            sb.append("### ").append(TITLES.getOrDefault(e.getKey(), e.getKey().name())).append('\n');
            for (MemoryRecord r : e.getValue()) {
                sb.append("- ").append(clip(r.value())).append('\n');
            }
        }
        return new Result(sb.toString(), kept, dropped, sb.length());
    }

    private String clip(String value) {
        if (value == null) {
            return "";
        }
        String v = value.replace('\n', ' ').trim();
        return v.length() <= MAX_LINE ? v : v.substring(0, MAX_LINE) + "…";
    }
}
