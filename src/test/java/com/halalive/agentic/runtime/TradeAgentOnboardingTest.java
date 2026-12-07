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
import com.halalive.agentic.session.SessionMemoryBridge;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 第二个业务智能体（外贸）接入样例：只写 Profile + 词表 + 三个调用点，框架零改动。
 */
class TradeAgentOnboardingTest {

    private static final String TRADE_RULES = """
            {"rules":[
              {"id":"moq","key":"fact_moq","meaning":"FACT","source":"EXPLICIT","confidenceK":900,
               "patterns":["MOQ\\\\s*(?:is|of|:)?\\\\s*([0-9][0-9,]*)","起订量\\\\s*(?:是|为)?\\\\s*([0-9][0-9,]*)"],
               "value":"起订量 {1}"},
              {"id":"incoterm","key":"fact_incoterm","meaning":"FACT","source":"EXPLICIT","confidenceK":900,
               "patterns":["\\\\b(FOB|CIF|CFR|DDP|EXW)\\\\b"],"value":"贸易条款 {1}"},
              {"id":"payment","key":"fact_payment_terms","meaning":"FACT","source":"EXPLICIT","confidenceK":900,
               "patterns":["T/T","L/C","信用证"],"value":"付款方式 {0}"}
            ]}
            """;

    @Test
    void tradeAgentReusesFrameworkWithOwnVocabulary(@TempDir Path tmp) {
        InMemoryMemoryStore store = new InMemoryMemoryStore();

        try (MemoryModules cs = MemoryModules.create(MemoryProfile.of("cs", 1),
                store, new InMemoryMemoryCache(), new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp));
             MemoryModules trade = MemoryModules.create(MemoryProfile.of("trade", 1, 2600),
                     store, new InMemoryMemoryCache(), new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {

            // 外贸词表发布到 TENANT 记忆（不是代码、不是配置文件）
            trade.publishRules(ExtractRuleSet.load(new ByteArrayInputStream(
                    TRADE_RULES.getBytes(StandardCharsets.UTF_8))), ScopePath.of("/g:halalive/t:1"), 1);

            Session tradeSession = Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:77",
                            SessionMemoryBridge.KEY_SPACE, "trade"))
                    .build();
            tradeSession.addMessage(Session.Message.builder().role("user")
                    .content("MOQ 5,000 pcs, we prefer FOB Jeddah, payment by T/T")
                    .timestamp(Instant.now()).build());

            // 三个调用点：抽 → 刷 → 取
            assertEquals(3, trade.bridge().afterTurn(tradeSession).size(), "外贸词表抽出 MOQ/条款/付款");
            trade.bridge().onSessionEnd(tradeSession);

            String block = trade.bridge().beforeTurn(tradeSession, "quote");
            assertTrue(block.contains("起订量 5,000"), "注入外贸事实");
            assertTrue(block.contains("FOB"), "注入贸易条款");

            // 客服空间看不到外贸记忆，也不受外贸词表影响
            Session csSession = Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42",
                            SessionMemoryBridge.KEY_SPACE, "cs"))
                    .build();
            assertTrue(cs.bridge().beforeTurn(csSession, "MOQ").isEmpty(), "记忆按空间隔离");

            csSession.addMessage(Session.Message.builder().role("user")
                    .content("MOQ 3000 pcs").timestamp(Instant.now()).build());
            assertEquals(0, cs.bridge().afterTurn(csSession).size(),
                    "外贸词表不会污染客服空间（客服词表里没有 MOQ）");
        }
    }

    @Test
    void publishingNewVocabularyTakesEffectWithoutRestart(@TempDir Path tmp) {
        InMemoryMemoryStore store = new InMemoryMemoryStore();
        try (MemoryModules trade = MemoryModules.create(MemoryProfile.of("trade", 1),
                store, new InMemoryMemoryCache(), new DefaultMemoryGate(), null, new MarkdownDocumentStore(tmp))) {

            Session s = Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SPACE, "trade"))
                    .build();
            s.addMessage(Session.Message.builder().role("user").content("payment by T/T").timestamp(Instant.now()).build());
            assertEquals(0, trade.bridge().afterTurn(s).size(), "默认词表不含付款方式");

            trade.publishRules(ExtractRuleSet.load(new ByteArrayInputStream(
                    TRADE_RULES.getBytes(StandardCharsets.UTF_8))), ScopePath.of("/g:halalive/t:1"), 1);

            Session next = Session.builder()
                    .extensions(Map.of(SessionMemoryBridge.KEY_SPACE, "trade"))
                    .build();
            next.addMessage(Session.Message.builder().role("user").content("payment by T/T").timestamp(Instant.now()).build());
            assertEquals(1, trade.bridge().afterTurn(next).size(), "发布后立刻生效，不用重启");
        }
    }
}
