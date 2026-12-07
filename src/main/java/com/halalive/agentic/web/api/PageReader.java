/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

import java.util.Map;

public interface PageReader {
    public boolean ready();

    public String missingHint();

    public Map<String, Object> read(String var1);
}

