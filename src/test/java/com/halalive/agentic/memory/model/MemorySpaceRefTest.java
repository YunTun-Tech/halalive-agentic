package com.halalive.agentic.memory.model;

import com.halalive.agentic.memory.enums.MemoryLifecycleType;
import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 物理空间与派生引用：空间隔离身份、引用可往返、可变维度不入引用。
 */
class MemorySpaceRefTest {

    @Test
    void blankSpaceFallsBackToDefault() {
        assertEquals(MemorySpaces.DEFAULT, MemorySpaces.normalize(null));
        assertEquals(MemorySpaces.DEFAULT, MemorySpaces.normalize("  "));
        assertEquals("default", record("").space());
    }

    @Test
    void spaceIsNormalizedAndValidated() {
        assertEquals("cs", MemorySpaces.normalize(" CS "));
        assertEquals("trade-eu", MemorySpaces.normalize("Trade-EU"));
        assertTrue(MemorySpaces.known("retail"));
        assertFalse(MemorySpaces.known("some_new_domain"));
        assertThrows(IllegalArgumentException.class, () -> MemorySpaces.normalize("客服"));
        assertThrows(IllegalArgumentException.class, () -> MemorySpaces.normalize("a".repeat(33)));
    }

    @Test
    void refRoundTrips() {
        MemoryRecord r = record(MemorySpaces.CS);
        MemoryRef ref = MemoryRef.of(r);

        assertEquals("cs:/t:halalive/cust:42#RULE#rule_dietary_pork", ref.format());
        assertEquals(ref, MemoryRef.parse(ref.format()));
        assertEquals(MemorySpaces.CS, ref.space());
        assertEquals(MemorySemanticType.RULE, ref.meaning());
    }

    @Test
    void refRejectsMalformedInput() {
        assertThrows(IllegalArgumentException.class, () -> MemoryRef.parse("no-separators"));
        assertThrows(IllegalArgumentException.class,
                () -> MemoryRef.parse("cs:/t:halalive/cust:42#NOT_A_TYPE#k"));
        assertThrows(IllegalArgumentException.class,
                () -> MemoryRef.parse("cs:/t:halalive/cust:42#RULE#"));
    }

    @Test
    void sameKeyInDifferentSpaceIsDifferentMemory() {
        MemoryRef cs = MemoryRef.of(record(MemorySpaces.CS));
        MemoryRef trade = MemoryRef.of(record(MemorySpaces.TRADE));

        assertNotEquals(cs, trade, "空间不同 → 引用不同，唯一键也不同");
        assertTrue(cs.sameSpace("cs"));
        assertFalse(cs.sameSpace(MemorySpaces.TRADE));
    }

    @Test
    void refIgnoresMutableDimensions() {
        MemoryRecord shortTerm = record(MemorySpaces.CS).toBuilder()
                .lifecycle(MemoryLifecycleType.SHORT_TERM).build();
        MemoryRecord longTerm = record(MemorySpaces.CS).toBuilder()
                .lifecycle(MemoryLifecycleType.LONG_TERM).build();

        assertEquals(MemoryRef.of(shortTerm), MemoryRef.of(longTerm),
                "生命周期提升不应改变身份引用");
    }

    @Test
    void queryCarriesSpace() {
        assertEquals(MemorySpaces.DEFAULT, MemoryQuery.builder().build().space());
        assertEquals("trade", MemoryQuery.builder().space("TRADE ").build().space());
    }

    private MemoryRecord record(String space) {
        return MemoryRecord.builder()
                .space(space)
                .tenantId(1)
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.RULE)
                .source(MemorySourceType.EXPLICIT)
                .key("rule_dietary_pork").value("不吃猪肉")
                .build();
    }
}
