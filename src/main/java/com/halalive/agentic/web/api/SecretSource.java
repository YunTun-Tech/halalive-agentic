/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

import java.util.Optional;

public interface SecretSource {
    public Optional<String> get(String var1);

    default public String get(String key, String defaultValue) {
        return this.get(key).filter(s -> !s.trim().isEmpty()).orElse(defaultValue);
    }
}

