/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.runtime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作区黑板：一次任务/一段会话内的临时槽位（L0）。
 *
 * <p>不进 Redis、不落库、不参与检索；任务结束即丢。
 * 典型用法：{@code put("current_task", "客户背调")}、{@code put("quoted_price", "2.35")}，
 * 需要跨轮保留时由 {@code ExperienceExtractor} 提炼成正式记忆。</p>
 *
 * @author devon
 */
public final class WorkspaceBlackboard {

    private final Map<String, String> slots = new ConcurrentHashMap<>();

    public void put(String key, String value) {
        if (key != null && value != null) {
            slots.put(key, value);
        }
    }

    public Optional<String> get(String key) {
        return Optional.ofNullable(key == null ? null : slots.get(key));
    }

    public String getOrDefault(String key, String fallback) {
        return get(key).orElse(fallback);
    }

    public void remove(String key) {
        if (key != null) {
            slots.remove(key);
        }
    }

    public void clear() {
        slots.clear();
    }

    public Map<String, String> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(slots));
    }

    public int size() {
        return slots.size();
    }
}
