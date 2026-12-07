/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.chat;

import java.util.Map;

public interface ChatPlugin {
    public String agentType();

    public Map<String, Object> catalogEntry();

    public Map<String, Object> respond(String var1, String var2);
}

