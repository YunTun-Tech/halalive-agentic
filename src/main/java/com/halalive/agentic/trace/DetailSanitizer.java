/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 明细脱敏与截断：字符串先 Redactor 再 clip；整体序列化超 MAX_BYTES 时退化为摘要。 */
public final class DetailSanitizer {

    public static final int MAX_STRING = 4000;
    public static final int MAX_BYTES = 32000;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DetailSanitizer() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> sanitize(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : payload.entrySet()) {
            safe.put(e.getKey(), walk(e.getValue()));
        }
        try {
            String json = MAPPER.writeValueAsString(safe);
            if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
                Map<String, Object> clipped = new LinkedHashMap<>();
                clipped.put("truncated", true);
                clipped.put("preview", Redactor.clip(json, 20000));
                return clipped;
            }
        } catch (Exception ignored) {
        }
        return safe;
    }

    private static Object walk(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof String s) {
            return Redactor.clip(Redactor.redact(s), MAX_STRING);
        }
        if (v instanceof Number || v instanceof Boolean) {
            return v;
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                out.put(String.valueOf(e.getKey()), walk(e.getValue()));
            }
            return out;
        }
        if (v instanceof Iterable<?> it) {
            List<Object> out = new ArrayList<>();
            for (Object o : it) {
                out.add(walk(o));
            }
            return out;
        }
        return Redactor.clip(Redactor.redact(String.valueOf(v)), MAX_STRING);
    }
}
