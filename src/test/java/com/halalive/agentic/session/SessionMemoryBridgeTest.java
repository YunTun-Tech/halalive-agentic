package com.halalive.agentic.session;

import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.extract.MemoryCandidate;
import com.halalive.agentic.memory.extract.RuleExperienceExtractor;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryCache;
import com.halalive.agentic.memory.impl.memory.InMemoryMemoryStore;
import com.halalive.agentic.memory.model.MemoryQuery;
import com.halalive.agentic.memory.runtime.DefaultMemoryGate;
import com.halalive.agentic.memory.runtime.DefaultMemoryManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 会话桥：一轮对话 → 抽取 → 落库 → 下一轮注入。
 */
class SessionMemoryBridgeTest {

    private final InMemoryMemoryStore store = new InMemoryMemoryStore();
    private final InMemoryMemoryCache cache = new InMemoryMemoryCache();
    private final DefaultMemoryManager manager =
            new DefaultMemoryManager(store, cache, new DefaultMemoryGate());
    private final SessionMemoryBridge bridge =
            new SessionMemoryBridge(manager, new RuleExperienceExtractor(), 1200);

    @Test
    void turnIsExtractedPersistedAndInjectedNextTurn() {
        Session session = Session.builder()
                .extensions(Map.of(
                        SessionMemoryBridge.KEY_SCOPE, "/t:halalive/team:cs/cust:42",
                        SessionMemoryBridge.KEY_SPACE, "cs",
                        SessionMemoryBridge.KEY_LANG, "zh"))
                .build();
        session.addMessage(Session.Message.builder()
                .role("user").content("我们不吃猪肉，请用英语沟通，每月采购 30000 个袋子")
                .timestamp(Instant.now()).build());

        // 1) 抽取：三条候选（禁忌 / 语言 / 采购量）
        List<MemoryCandidate> candidates = bridge.afterTurn(session);
        assertEquals(3, candidates.size());
        assertTrue(candidates.stream().anyMatch(c -> c.key().equals("rule_dietary_pork")));

        // 2) 会话结束刷出 → 落库
        assertEquals(3, bridge.onSessionEnd(session));
        assertEquals(3, store.size());

        // 3) 下一轮开始 → 注入，且规则排在最前
        String block = bridge.beforeTurn(session, "报价多少");
        assertTrue(block.contains("### 硬约束"));
        assertTrue(block.contains("不吃猪肉"));
        assertTrue(block.indexOf("不吃猪肉") < block.indexOf("沟通语言"));
        assertEquals(3, session.getExtensions().get(SessionMemoryBridge.KEY_LOADED));
    }

    @Test
    void scopeFallsBackToAgentWhenNotConfigured() {
        Session session = Session.builder().build();
        session.addMessage(Session.Message.builder().role("user").content("hi").build());

        assertEquals("/agent:default", bridge.scopePath(session).value());
        assertEquals("default", bridge.space(session));
        assertTrue(bridge.beforeTurn(session, null).isEmpty(), "没有记忆时返回空串");
    }

    @Test
    void recordUsesDeepestScopeAndMeaningDefaults() {
        Session session = Session.builder()
                .extensions(Map.of(SessionMemoryBridge.KEY_SCOPE, "/t:halalive/cust:42"))
                .build();
        MemoryCandidate candidate = new MemoryCandidate("rule_dietary_pork",
                MemorySemanticType.RULE, "不吃猪肉", MemorySourceType.EXPLICIT, 1000, "e1");

        var record = bridge.toRecord(session, candidate);
        assertEquals(MemoryScopeType.CUSTOMER, record.scope());
        assertEquals(42L, record.scopeRefId());
        assertTrue(record.loadPolicy().name().equals("ALWAYS"), "规则必须 P0 注入");
        assertEquals(950, record.importanceK());
        assertFalse(record.scopePath().isEmpty());
    }

    @Test
    void taskSessionWithExtractDisabledWritesNothing() {
        // 任务型入口：入参是任务 JSON（含 channel: EMAIL），不是客户发言 → 必须关抽取，否则每跑一次写一条垃圾偏好
        Session session = Session.builder()
                .extensions(Map.of(
                        SessionMemoryBridge.KEY_SCOPE, "/g:halalive/t:1/cust:42",
                        SessionMemoryBridge.KEY_SPACE, "crm",
                        SessionMemoryBridge.KEY_EXTRACT, "false"))
                .build();
        session.addMessage(Session.Message.builder()
                .role("user").content("{\"userId\":42,\"channel\":\"EMAIL\",\"language\":\"en\"}")
                .timestamp(Instant.now()).build());

        assertTrue(bridge.afterTurn(session).isEmpty());
        assertEquals(0, bridge.onSessionEnd(session));
        assertEquals(0, store.size());
    }

    @Test
    void managerSearchSeesPersistedMemory() {
        Session session = Session.builder()
                .extensions(Map.of(SessionMemoryBridge.KEY_SPACE, "cs"))
                .build();
        session.addMessage(Session.Message.builder().role("user").content("我们不喝酒").build());
        bridge.afterTurn(session);
        bridge.onSessionEnd(session);

        assertEquals(1, manager.search("cs", "喝酒", 10).size());
        assertEquals(0, manager.search("trade", "喝酒", 10).size(), "跨空间不可见");
        assertTrue(manager.load(MemoryQuery.builder().space("cs").build()).records().size() >= 1);
    }
}
