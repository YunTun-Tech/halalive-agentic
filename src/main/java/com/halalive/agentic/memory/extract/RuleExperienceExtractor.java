/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.MemoryTurn.Role;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则版经验抽取：词表与输出模板全部来自 {@link ExtractRuleSet}（JSON 配置），代码里不写死任何业务词。
 *
 * <p>只读用户发言（assistant/tool 的话不能当事实来源）；同一 key 只保留首次命中。</p>
 *
 * <p>为何保留规则版：零依赖、可解释、可审计，覆盖 80% 的高确定性表达；
 * 长尾交给 LLM 版（实现同一接口，输出同一 {@link MemoryCandidate}，仍过闸门）。</p>
 *
 * @author devon
 */
public final class RuleExperienceExtractor implements ExperienceExtractor {

    private static final class CompiledRule {
        final RuleSpec spec;
        final List<Pattern> patterns;

        CompiledRule(RuleSpec spec) {
            this.spec = spec;
            this.patterns = spec.compiled();
        }
    }

    private final List<CompiledRule> rules;

    public RuleExperienceExtractor() {
        this(ExtractRuleSet.defaults());
    }

    /** 生产入口：规则来自系统级记忆（GLOBAL/TENANT），没有才是出厂种子。 */
    public static RuleExperienceExtractor fromMemory(String space,
                                                     com.halalive.agentic.memory.spi.MemoryStore store,
                                                     long tenantId) {
        return new RuleExperienceExtractor(MemoryRuleSource.resolve(space, store, tenantId));
    }

    public RuleExperienceExtractor(ExtractRuleSet ruleSet) {
        List<CompiledRule> compiled = new ArrayList<>();
        for (RuleSpec spec : ruleSet.rules()) {
            compiled.add(new CompiledRule(spec));
        }
        this.rules = List.copyOf(compiled);
    }

    @Override
    public List<MemoryCandidate> extract(String space, List<MemoryTurn> turns) {
        Map<String, MemoryCandidate> found = new LinkedHashMap<>();
        if (turns == null) {
            return List.of();
        }
        for (MemoryTurn turn : turns) {
            if (turn.role() != Role.USER || turn.text() == null) {
                continue;
            }
            for (CompiledRule rule : rules) {
                if (found.containsKey(rule.spec.key())) {
                    continue;
                }
                Matcher m = firstMatch(rule.patterns, turn.text());
                if (m == null) {
                    continue;
                }
                String value = render(rule.spec.template(), m);
                if (value.isEmpty()) {
                    continue;
                }
                found.put(rule.spec.key(), new MemoryCandidate(
                        rule.spec.key(),
                        rule.spec.meaningType(),
                        value,
                        rule.spec.sourceType(),
                        rule.spec.confidenceK(),
                        "session-turn:" + turn.at()));
            }
        }
        return new ArrayList<>(found.values());
    }

    private Matcher firstMatch(List<Pattern> patterns, String text) {
        for (Pattern p : patterns) {
            Matcher m = p.matcher(text);
            if (m.find()) {
                return m;
            }
        }
        return null;
    }

    /** 模板占位：{0} 整段，{n} 第 n 组；缺失的组按空串处理。 */
    private String render(String template, Matcher m) {
        if (template == null || template.isBlank()) {
            return "";
        }
        String out = template;
        for (int i = 0; i <= m.groupCount(); i++) {
            String g = i == 0 ? m.group() : m.group(i);
            out = out.replace("{" + i + "}", g == null ? "" : g.trim());
        }
        return out.replaceAll("\\s{2,}", " ").trim();
    }
}
