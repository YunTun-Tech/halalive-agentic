/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.tool;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ToolRunBudget {
    private static final String NO_SESSION = "__no_session__";
    private final int max;
    private final long windowMs;
    private final Map<String, Integer> used = new ConcurrentHashMap<String, Integer>();
    private final Map<String, Long> windowStart = new ConcurrentHashMap<String, Long>();

    public ToolRunBudget(int max, long windowMs) {
        this.max = max;
        this.windowMs = windowMs;
    }

    public boolean acquire(String sessionId) {
        int n;
        String key = sessionId == null || sessionId.isBlank() ? NO_SESSION : sessionId;
        long now = System.currentTimeMillis();
        Long start = this.windowStart.get(key);
        if (start == null || now - start > this.windowMs) {
            this.windowStart.put(key, now);
            this.used.put(key, 0);
        }
        if ((n = this.used.getOrDefault(key, 0).intValue()) >= this.max) {
            if (this.used.size() > 1000) {
                this.windowStart.entrySet().removeIf(e -> now - (Long)e.getValue() > this.windowMs);
                this.used.keySet().retainAll(this.windowStart.keySet());
            }
            return false;
        }
        this.used.put(key, n + 1);
        return true;
    }

    public int max() {
        return this.max;
    }
}

