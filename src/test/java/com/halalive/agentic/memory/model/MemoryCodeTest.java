/*
 * Copyright 2023-2026 halalive.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.halalive.agentic.memory.model;

import com.halalive.agentic.memory.enums.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 编码稳定性 + 内存对象约束。
 *
 * @author devon
 */
class MemoryCodeTest {

    @Test
    void codesAreStableAndUnique() {
        int[][] expected = {
                // scope: 路径顺序，TEAM 在 USER 之前
                {MemoryScopeType.GLOBAL.code(), 1}, {MemoryScopeType.TENANT.code(), 2},
                {MemoryScopeType.TEAM.code(), 3}, {MemoryScopeType.USER.code(), 4},
                {MemoryScopeType.SESSION.code(), 10},
                // meaning
                {MemorySemanticType.FACT.code(), 1}, {MemorySemanticType.RULE.code(), 8},
                {MemorySemanticType.DECISION.code(), 10},
                // lifecycle
                {MemoryLifecycleType.EPHEMERAL.code(), 1}, {MemoryLifecycleType.PERSISTENT.code(), 5},
                // load policy: code == P0..P5
                {MemoryLoadPolicy.ALWAYS.code(), 0}, {MemoryLoadPolicy.NEVER.code(), 5},
                // storage
                {MemoryStorageType.RUNTIME.code(), 0}, {MemoryStorageType.MYSQL.code(), 4},
                {MemoryStorageType.GRAPH_INDEX.code(), 6}
        };
        for (int[] pair : expected) {
            assertEquals(pair[1], pair[0]);
        }
        assertEquals(2, MemoryStorageType.OBJECT_STORAGE.level());
        assertEquals(3, MemoryStorageType.MYSQL.level());
    }

    @Test
    void nameCodeRoundTrip() {
        for (MemorySemanticType t : MemorySemanticType.values()) {
            assertEquals(t, MemoryCodes.of(MemorySemanticType.class, t.code()));
            assertEquals(t, MemoryCodes.byName(MemorySemanticType.class, t.name().toLowerCase()));
        }
        for (MemoryScopeType t : MemoryScopeType.values()) {
            assertEquals(t, MemoryCodes.byName(MemoryScopeType.class, t.label()));
        }
    }

    @Test
    void unknownCodeFailsLoudly() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> MemoryCodes.of(MemorySemanticType.class, 99));
        assertTrue(e.getMessage().contains("allowed="));
    }

    @Test
    void recordStoresCodesAndDecodesToEnums() {
        ScopePath path = ScopePath.builder()
                .append(MemoryScopeType.TENANT, "halalive")
                .append(MemoryScopeType.CUSTOMER, "42")
                .append(MemoryScopeType.CONTACT, "9")
                .build();

        MemoryRecord r = MemoryRecord.builder()
                .scope(MemoryScopeType.CONTACT)
                .scopeRefId(9)
                .scopePath(path)
                .meaning(MemorySemanticType.RULE)
                .lifecycle(MemoryLifecycleType.PERSISTENT)
                .storage(MemoryStorageType.MYSQL)
                .loadPolicy(MemoryLoadPolicy.ALWAYS)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(1000)
                .importanceK(950)
                .status(MemoryStatus.ACTIVE)
                .key("rule_dietary_pork")
                .value("不吃猪肉")
                .build();

        assertEquals(8, r.meaningCode());
        assertEquals(5, r.lifecycleCode());
        assertEquals(0, r.loadPolicyCode());
        assertEquals(MemorySemanticType.RULE, r.meaning());
        assertEquals(1.0, r.confidence());
        assertEquals("/t:halalive/cust:42/contact:9", r.scopePath());
        assertEquals(3, path.depth());
        assertEquals(3, path.ancestors().size());
    }

    @Test
    void illegalCombinationsRejected() {
        assertThrows(IllegalArgumentException.class, () -> base()
                .lifecycle(MemoryLifecycleType.EPHEMERAL)
                .storage(MemoryStorageType.MYSQL)
                .build(), "EPHEMERAL must stay in L0");

        assertThrows(IllegalArgumentException.class, () -> base()
                .lifecycle(MemoryLifecycleType.PERSISTENT)
                .validTo(System.currentTimeMillis() + 1000)
                .build(), "PERSISTENT cannot carry validTo");

        assertThrows(IllegalArgumentException.class, () -> base()
                .storage(MemoryStorageType.VECTOR_INDEX)
                .build(), "L4 cannot be primary");
    }


    @Test
    void storageDerivedWhenUnset() {
        MemoryRecord longTerm = minimal(MemoryLifecycleType.LONG_TERM).build();
        assertEquals(MemoryStorageType.MYSQL, longTerm.storage());

        MemoryRecord shortTerm = minimal(MemoryLifecycleType.SHORT_TERM).build();
        assertEquals(MemoryStorageType.REDIS, shortTerm.storage());

        MemoryRecord ephemeral = minimal(MemoryLifecycleType.EPHEMERAL).build();
        assertEquals(MemoryStorageType.RUNTIME, ephemeral.storage());
        assertEquals(0, ephemeral.storage().level());
    }

    @Test
    void missingScopeOrMeaningFailsWithClearMessage() {
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> MemoryRecord.builder().meaning(MemorySemanticType.FACT).key("k").value("v").build());
        assertTrue(e1.getMessage().contains("scope not set"));

        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> MemoryRecord.builder().scope(MemoryScopeType.CUSTOMER).key("k").value("v").build());
        assertTrue(e2.getMessage().contains("meaning not set"));
    }

    private MemoryRecord.Builder minimal(MemoryLifecycleType lifecycle) {
        return MemoryRecord.builder()
                .scope(MemoryScopeType.CUSTOMER).scopeRefId(42)
                .scopePath(ScopePath.of("/t:halalive/cust:42"))
                .meaning(MemorySemanticType.FACT)
                .lifecycle(lifecycle)
                .source(MemorySourceType.OBSERVED)
                .key("k").value("v");
    }

    private MemoryRecord.Builder base() {
        return MemoryRecord.builder()
                .scope(MemoryScopeType.CONTACT).scopeRefId(9)
                .scopePath(ScopePath.of("/t:halalive/cust:42/contact:9"))
                .meaning(MemorySemanticType.RULE)
                .lifecycle(MemoryLifecycleType.LONG_TERM)
                .storage(MemoryStorageType.MYSQL)
                .loadPolicy(MemoryLoadPolicy.ALWAYS)
                .source(MemorySourceType.EXPLICIT)
                .confidenceK(950).importanceK(900)
                .status(MemoryStatus.ACTIVE)
                .key("rule_x").value("v");
    }
}
