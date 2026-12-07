package com.halalive.agentic.memory.skill;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 经验 → 技能草稿 → SKILL.md。
 */
class SkillComposerTest {

    private final SkillComposer composer = new SkillComposer();

    @Test
    void procedureBecomesSkillWithSteps(@TempDir Path tmp) throws Exception {
        MemoryRecord procedure = record(MemorySemanticType.PROCEDURE, "proc_customer_dd",
                "1. 查海关编码 2. 核对认证 3. 出报价；4. 记录跟进");

        Optional<SkillDraft> draft = composer.compose(procedure);
        assertTrue(draft.isPresent());
        assertEquals("customer-dd", draft.get().name());
        assertEquals(4, draft.get().steps().size());

        String path = new MarkdownSkillWriter(tmp).write(draft.get());
        Path file = Path.of(path);
        assertTrue(Files.exists(file));
        String text = Files.readString(file);
        assertTrue(text.startsWith("---\nname: customer-dd"));
        assertTrue(text.contains("## 何时使用"));
        assertTrue(text.contains("1. 查海关编码"));
        assertTrue(text.contains("来源记忆"));
    }

    @Test
    void nonProceduralRecordsDoNotBecomeSkills() {
        assertTrue(composer.compose(record(MemorySemanticType.FACT, "fact_hq_city", "总部在迪拜")).isEmpty());
        assertEquals(0, composer.composeAll(List.of(
                record(MemorySemanticType.FACT, "fact_hq_city", "总部在迪拜"),
                record(MemorySemanticType.PREFERENCE, "pref_lang", "中文"))).size());
    }

    private MemoryRecord record(MemorySemanticType meaning, String key, String value) {
        return MemoryRecord.builder()
                .space("cs").tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(meaning).source(MemorySourceType.EXPLICIT)
                .confidenceK(1000).importanceK(900)
                .key(key).value(value).build();
    }
}
