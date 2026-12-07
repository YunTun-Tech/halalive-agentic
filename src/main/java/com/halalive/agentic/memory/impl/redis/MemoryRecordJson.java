/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.redis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.halalive.agentic.memory.enums.MemoryCodes;
import com.halalive.agentic.memory.enums.MemoryLifecycleType;
import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.enums.MemoryStorageType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;

import java.util.ArrayList;
import java.util.List;

/**
 * 缓存用的紧凑 JSON：枚举写名字（人可读、可排查），其余写原值。
 *
 * <p>为什么不整体用 Jackson 序列化 MemoryRecord：它有 builder 与派生字段，
 * 反射序列化会带出一堆噪声；这里显式定义 24 个字段，稳定、可演进。</p>
 *
 * @author devon
 */
final class MemoryRecordJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private MemoryRecordJson() {
    }

    static String listToJson(List<MemoryRecord> records) {
        try {
            var arr = MAPPER.createArrayNode();
            for (MemoryRecord r : records) {
                arr.add(toNode(r));
            }
            return MAPPER.writeValueAsString(arr);
        } catch (Exception e) {
            throw new IllegalStateException("serialize records failed", e);
        }
    }

    static List<MemoryRecord> listFromJson(String json) {
        List<MemoryRecord> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            for (JsonNode n : MAPPER.readTree(json)) {
                out.add(fromNode(n));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("deserialize records failed", e);
        }
    }

    private static ObjectNode toNode(MemoryRecord r) {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("id", r.id());
        n.put("space", r.space());
        n.put("tenantId", r.tenantId());
        n.put("scope", r.scope().name());
        n.put("scopeRefId", r.scopeRefId());
        n.put("scopePath", r.scopePath());
        n.put("meaning", r.meaning().name());
        n.put("lifecycle", r.lifecycle().name());
        n.put("storage", r.storage().name());
        n.put("loadPolicy", r.loadPolicy().name());
        n.put("source", r.source().name());
        n.put("confidenceK", r.confidenceK());
        n.put("importanceK", r.importanceK());
        n.put("status", r.status().name());
        n.put("version", r.version());
        n.put("validFrom", r.validFrom());
        n.put("validTo", r.validTo());
        n.put("key", r.key());
        n.put("value", r.value());
        n.put("lang", r.lang());
        n.put("evidence", r.evidence());
        n.put("createdAt", r.createdAt());
        n.put("updatedAt", r.updatedAt());
        n.put("hitCount", r.hitCount());
        return n;
    }

    private static MemoryRecord fromNode(JsonNode n) {
        return MemoryRecord.builder()
                .id(n.path("id").asLong())
                .space(n.path("space").asText("default"))
                .tenantId(n.path("tenantId").asLong())
                .scope(MemoryCodes.byName(MemoryScopeType.class, n.path("scope").asText()))
                .scopeRefId(n.path("scopeRefId").asLong())
                .scopePath(ScopePath.of(n.path("scopePath").asText("/")))
                .meaning(MemoryCodes.byName(MemorySemanticType.class, n.path("meaning").asText()))
                .lifecycle(MemoryCodes.byName(MemoryLifecycleType.class, n.path("lifecycle").asText()))
                .storage(MemoryCodes.byName(MemoryStorageType.class, n.path("storage").asText()))
                .loadPolicy(MemoryCodes.byName(MemoryLoadPolicy.class, n.path("loadPolicy").asText()))
                .source(MemoryCodes.byName(MemorySourceType.class, n.path("source").asText()))
                .confidenceK(n.path("confidenceK").asInt(800))
                .importanceK(n.path("importanceK").asInt(600))
                .status(MemoryCodes.byName(MemoryStatus.class, n.path("status").asText()))
                .version(n.path("version").asInt(1))
                .validFrom(n.path("validFrom").asLong())
                .validTo(n.path("validTo").asLong())
                .key(n.path("key").asText())
                .value(n.path("value").asText(""))
                .lang(n.path("lang").asText(""))
                .evidence(n.path("evidence").asText(""))
                .createdAt(n.path("createdAt").asLong())
                .updatedAt(n.path("updatedAt").asLong())
                .hitCount(n.path("hitCount").asInt())
                .build();
    }
}
