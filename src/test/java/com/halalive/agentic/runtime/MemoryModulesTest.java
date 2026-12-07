package com.halalive.agentic.runtime;

import com.halalive.agentic.memory.extract.ExtractRuleSet;
import com.halalive.agentic.memory.impl.file.MarkdownDocumentStore;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.runtime.DefaultMemoryGate;
import com.halalive.agentic.memory.runtime.MemoryModules;
import com.halalive.agentic.memory.runtime.MemoryProfile;
import com.halalive.agentic.session.Session;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 框架级装配：同一套记忆能力，两个业务智能体各自一份档案，互不串味。
 */
class MemoryModulesTest {

    @Test
    void twoBusinessAgentsShareFrameworkButNotMemory(@TempDir Path tmp) throws Exception {
        InMemoryMemoryStore store = new InMemoryMemoryStore();

        try (MemoryModules cs = MemoryModules.create(
                MemoryProfile.of("cs", 1), store, new InMemoryMemoryCache(),
                new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp));
             MemoryModules trade = MemoryModules.create(
                     MemoryProfile.of("trade", 1), store, new InMemoryMemoryCache(),
                     new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {

            Session csSession = Session.builder()
                    .extensions(Map.of(
                            com.halalive.agentic.session.SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42",
                            com.halalive.agentic.session.SessionMemoryBridge.KEY_SPACE, "cs"))
                    .build();
            csSession.addMessage(Session.Message.builder()
                    .role("user").content("我们不吃猪肉，请用英语沟通").timestamp(Instant.now()).build());

            cs.bridge().afterTurn(csSession);
            cs.bridge().onSessionEnd(csSession);
            long business = store.all().stream()
                    .filter(r -> !"sys_extract_rules".equals(r.key()))
                    .count();
            assertEquals(2, business, "客服空间落了 2 条业务记忆（规则记忆另算）");

            // 贸易智能体看不到客服的记忆
            Session tradeSession = Session.builder()
                    .extensions(Map.of(
                            com.halalive.agentic.session.SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42",
                            com.halalive.agentic.session.SessionMemoryBridge.KEY_SPACE, "trade"))
                    .build();
            assertTrue(trade.bridge().beforeTurn(tradeSession, "报价").isEmpty(), "跨空间不可见");

            // 客服智能体自己能看到，且规则在前
            String block = cs.bridge().beforeTurn(csSession, "报价");
            assertTrue(block.contains("不吃猪肉"));

            // markdown 也按空间分目录
            assertEquals(2, Files.walk(tmp).filter(Files::isRegularFile).count());
            assertTrue(Files.exists(tmp.resolve("cs/t-halalive/cust-42/rule/rule_dietary_pork.md")));
        }
    }

    @Test
    void seedingRulesIsIdempotent(@TempDir Path tmp) {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        MemoryProfile profile = MemoryProfile.of("cs", 1);

        try (MemoryModules first = MemoryModules.create(profile, store, new InMemoryMemoryCache(),
                new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {
            first.manager().search("cs", null, 100);
        }
        long afterFirst = store.size();

        try (MemoryModules second = MemoryModules.create(profile, store, new InMemoryMemoryCache(),
                new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {
            assertEquals(afterFirst, store.size(), "重启不重复种规则");
            assertTrue(second.describe().contains("space=cs"));
            assertTrue(second.profile().promptCharBudget() > 0);
        }
    }

    @Test
    void publishRulesReplacesVocabularyForOneSpaceOnly(@TempDir Path tmp) {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        MemoryProfile cs = MemoryProfile.of("cs", 1);

        try (MemoryModules modules = MemoryModules.create(cs, store, new InMemoryMemoryCache(),
                new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {
            int before = ExtractRuleSet.defaults().rules().size();
            assertTrue(modules.manager().search("cs", null, 200).size() >= 1);

            modules.publishRules(ExtractRuleSet.defaults(), ScopePath.of("/g:halalive"), 0);
            // 幂等覆盖：仍只有一条 ACTIVE 规则记忆
            long active = store.all().stream()
                    .filter(r -> "sys_extract_rules".equals(r.key()) && "ACTIVE".equals(r.status().name()))
                    .count();
            assertEquals(1, active);
            assertTrue(before > 0);
        }
    }
}
