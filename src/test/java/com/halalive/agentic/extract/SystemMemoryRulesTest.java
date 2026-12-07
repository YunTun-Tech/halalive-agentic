package com.halalive.agentic.extract;

import com.halalive.agentic.memory.extract.ExtractRuleSet;
import com.halalive.agentic.memory.extract.MemoryCandidate;
import com.halalive.agentic.memory.extract.MemoryRuleSource;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.MemoryTurn;
import com.halalive.agentic.memory.model.ScopePath;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 规则应住在系统级记忆（GLOBAL / TENANT），不是配置文件、更不是代码。
 */
class SystemMemoryRulesTest {

    private final InMemoryMemoryStore store = new InMemoryMemoryStore();

    @Test
    void seededGlobalRulesAreReadFromMemory() {
        long id = MemoryRuleSource.seed("cs", store, ExtractRuleSet.defaults());
        assertTrue(id > 0);

        MemoryRecord rule = store.findById(id).orElseThrow();
        assertEquals("sys_extract_rules", rule.key());
        assertEquals("/g:halalive", rule.scopePath());
        assertEquals("PROCEDURE", rule.meaning().name());
        assertEquals("NEVER", rule.loadPolicy().name(), "规则给程序读，不能进提示词");

        ExtractRuleSet resolved = MemoryRuleSource.resolve("cs", store, 0);
        assertTrue(resolved.rules().size() >= 8);

        RuleExperienceExtractor extractor = RuleExperienceExtractor.fromMemory("cs", store, 0);
        List<MemoryCandidate> out = extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.USER, "我们不吃猪肉", 1L)));
        assertEquals(1, out.size());
        assertEquals("rule_dietary_pork", out.get(0).key());
    }

    @Test
    void overwriteReplacesVocabularyAndBumpsVersion() {
        MemoryRuleSource.seed("cs", store, ExtractRuleSet.defaults());

        ExtractRuleSet custom = ExtractRuleSet.load(new ByteArrayInputStream(("""
                {"rules":[{"id":"no-gelatin","key":"rule_no_gelatin","meaning":"RULE",
                 "source":"EXPLICIT","confidenceK":1000,
                 "patterns":["不要明胶"],"value":"不要明胶"}]}
                """).getBytes(StandardCharsets.UTF_8)));
        MemoryRuleSource.overwrite("cs", store, ScopePath.of("/g:halalive"), 0, custom);

        ExtractRuleSet resolved = MemoryRuleSource.resolve("cs", store, 0);
        assertEquals(1, resolved.rules().size(), "记忆里的词表整体替换出厂词表");

        RuleExperienceExtractor extractor = new RuleExperienceExtractor(resolved);
        assertTrue(extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.USER, "我们不吃猪肉", 1L))).isEmpty(),
                "旧词已下架");
        assertEquals(1, extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.USER, "包装不要明胶", 2L))).size());

        long active = store.find(ScopePath.of("/g:halalive"),
                List.of(com.halalive.agentic.memory.enums.MemorySemanticType.PROCEDURE.code()), 50).stream().filter(r -> "sys_extract_rules".equals(r.key())).count();
        assertEquals(1, active, "同一时刻只有一条 ACTIVE");
        assertTrue(store.all().stream().anyMatch(r -> "UPDATED".equals(r.status().name()) && r.version() == 1));
        assertTrue(store.all().stream().anyMatch(r -> "ACTIVE".equals(r.status().name()) && r.version() == 2));
    }

    @Test
    void tenantRulesWinOverGlobal() {
        MemoryRuleSource.seed("cs", store, ExtractRuleSet.defaults());
        ExtractRuleSet tenant = ExtractRuleSet.load(new ByteArrayInputStream(("""
                {"rules":[{"id":"tenant-only","key":"rule_tenant_only","meaning":"RULE",
                 "source":"EXPLICIT","confidenceK":1000,
                 "patterns":["仅企业规则"],"value":"仅企业规则"}]}
                """).getBytes(StandardCharsets.UTF_8)));
        MemoryRuleSource.overwrite("cs", store, ScopePath.of("/g:halalive/t:1"), 1, tenant);

        assertEquals(1, MemoryRuleSource.resolve("cs", store, 1).rules().size(), "企业词表优先");
        assertTrue(MemoryRuleSource.resolve("cs", store, 0).rules().size() >= 8, "其他企业仍用全局词表");
    }

    @Test
    void emptyStoreFallsBackToFactorySeed() {
        ExtractRuleSet resolved = MemoryRuleSource.resolve("cs", store, 0);
        assertTrue(resolved.rules().size() >= 8);
        assertFalse(resolved.rules().isEmpty());
    }
}
