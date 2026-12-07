/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

import java.util.List;
import java.util.Map;

public interface WebSearchProvider {
    public String name();

    public boolean ready();

    public String missingHint();

    public List<Map<String, Object>> search(String var1, Integer var2, Boolean var3, String var4);
}

