package com.halalive.agentic.extract;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.extract.ExtractRuleSet;
import com.halalive.agentic.memory.extract.MemoryCandidate;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.model.MemoryTurn;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 抽取规则来自配置：改 JSON 即可新增词表，不用改代码、不用发版。
 */
class ExtractRuleConfigTest {

    @Test
    void defaultsComeFromClasspathResource() {
        ExtractRuleSet set = ExtractRuleSet.defaults();
        assertTrue(set.rules().size() >= 8, "默认规则应覆盖禁忌/语言/渠道/位置/数量");
        assertTrue(set.rules().stream().anyMatch(r -> r.key().equals("rule_dietary_pork")));
    }

    @Test
    void customRuleTakesEffectWithoutCodeChange() {
        String json = """
                {"rules":[
                  {"id":"no-gelatin","key":"rule_no_gelatin","meaning":"RULE","source":"EXPLICIT",
                   "confidenceK":1000,"patterns":["不要明胶","no\\\\s*gelatin"],
                   "value":"不要明胶"}
                ]}
                """;
        ExtractRuleSet set = ExtractRuleSet.load(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        RuleExperienceExtractor extractor = new RuleExperienceExtractor(set);

        List<MemoryCandidate> out = extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.USER, "包装不要明胶，谢谢", 1L)));

        assertTrue(out.size() == 1);
        assertTrue(out.get(0).key().equals("rule_no_gelatin"));
        assertTrue(out.get(0).meaning() == MemorySemanticType.RULE);
        assertTrue(out.get(0).value().equals("不要明胶"));
    }

    @Test
    void badConfigFailsFast() {
        String bad = """
                {"rules":[{"id":"x","key":"BAD KEY","meaning":"RULE","source":"EXPLICIT","patterns":["a"],"value":"v"}]}
                """;
        assertThrows(IllegalArgumentException.class, () -> ExtractRuleSet.load(
                new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8))));

        String unknownMeaning = """
                {"rules":[{"id":"y","key":"rule_y","meaning":"NOT_A_TYPE","source":"EXPLICIT","patterns":["a"],"value":"v"}]}
                """;
        assertThrows(IllegalArgumentException.class, () -> ExtractRuleSet.load(
                new ByteArrayInputStream(unknownMeaning.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void emptyRuleSetIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ExtractRuleSet.load(
                new ByteArrayInputStream("{\"rules\":[]}".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void assistantMessagesStillIgnored() {
        RuleExperienceExtractor extractor = new RuleExperienceExtractor();
        List<MemoryCandidate> out = extractor.extract("cs", List.of(
                new MemoryTurn(MemoryTurn.Role.ASSISTANT, "no pork", 1L)));
        assertTrue(out.isEmpty(), "assistant 的话不算事实");
        assertFalse(out.stream().anyMatch(c -> c.key().equals("rule_dietary_pork")));
    }
}
