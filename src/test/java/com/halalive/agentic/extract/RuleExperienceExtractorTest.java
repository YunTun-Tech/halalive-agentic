package com.halalive.agentic.extract;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.extract.MemoryCandidate;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.model.MemoryTurn;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleExperienceExtractorTest {

    private final RuleExperienceExtractor extractor = new RuleExperienceExtractor();

    @Test
    void extractsChinesePreferencesAndFacts() {
        List<MemoryCandidate> out = extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.USER, "我们不吃猪肉，用中文沟通，总部在迪拜，每月采购 3,000 箱", 1L)));

        assertEquals(4, out.size());
        assertTrue(out.stream().anyMatch(c -> c.key().equals("rule_dietary_pork")
                && c.meaning() == MemorySemanticType.RULE));
        assertTrue(out.stream().anyMatch(c -> c.key().equals("pref_lang")
                && c.value().contains("中文")));
        assertTrue(out.stream().anyMatch(c -> c.key().equals("fact_monthly_volume")
                && c.value().contains("3,000")));
        assertTrue(out.stream().anyMatch(c -> c.key().equals("fact_hq_city")
                && c.value().contains("迪拜")));
    }

    @Test
    void ignoresAssistantTextAndDeduplicates() {
        List<MemoryCandidate> out = extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.ASSISTANT, "no pork", 1L),
                new MemoryTurn(MemoryTurn.Role.USER, "no pork please", 2L),
                new MemoryTurn(MemoryTurn.Role.USER, "we do not eat pork, no pork", 3L)));

        assertEquals(1, out.size(), "assistant 的话不算事实，重复只留一条");
        assertEquals("rule_dietary_pork", out.get(0).key());
    }
}
