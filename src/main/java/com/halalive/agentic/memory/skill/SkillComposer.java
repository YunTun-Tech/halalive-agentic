/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.skill;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 从记忆提炼技能草稿：只认 PROCEDURE（怎么做）与 REFLECTION（教训），其余类型不生成技能。
 *
 * <p>命名规则：{@code proc_customer_dd} → 技能名 {@code customer-dd}（去掉前缀、下划线转连字符）。</p>
 *
 * @author devon
 */
public final class SkillComposer {

    public Optional<SkillDraft> compose(MemoryRecord r) {
        if (r.meaning() != MemorySemanticType.PROCEDURE && r.meaning() != MemorySemanticType.REFLECTION) {
            return Optional.empty();
        }
        List<String> steps = splitSteps(r.value());
        if (steps.isEmpty()) {
            return Optional.empty();
        }
        String name = name(r.key());
        String when = r.meaning() == MemorySemanticType.PROCEDURE
                ? "当需要执行「" + r.key().replaceFirst("^(proc|procedure)_", "") + "」相关任务时"
                : "当遇到类似情形、需要复用这条经验时";
        return Optional.of(new SkillDraft(name, clip(r.value(), 60), when, steps,
                List.of(MemoryRef.of(r).format())));
    }

    public List<SkillDraft> composeAll(List<MemoryRecord> records) {
        List<SkillDraft> out = new ArrayList<>();
        for (MemoryRecord r : records) {
            compose(r).ifPresent(out::add);
        }
        return out;
    }

    /** 步骤切分：换行 / 分号 / 中文顿号 / "1." 有序列表。 */
    private List<String> splitSteps(String value) {
        List<String> out = new ArrayList<>();
        if (value == null || value.isBlank()) {
            return out;
        }
        for (String part : value.split("\\r?\\n|[；;]|(?=\\d+[.、])")) {
            String s = part.replaceAll("^\\s*\\d+[.、]\\s*", "").trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    private String name(String key) {
        String s = key == null ? "" : key.replaceFirst("^(proc|procedure|reflection)_", "");
        s = s.replace('_', '-');
        return s.isBlank() ? "memory-skill" : s;
    }

    private String clip(String v, int max) {
        String s = v == null ? "" : v.replace('\n', ' ').trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}
