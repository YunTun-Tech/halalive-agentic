/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 标准协议④：A2A 消息（role: user / agent）。
 *
 * @author devon
 */
@Data
@Builder
public class A2aMessage {

    private String messageId;
    private String taskId;
    private String contextId;
    /** user / agent。 */
    private String role;
    @Builder.Default
    private List<A2aPart> parts = List.of();
    private Map<String, Object> metadata;

    public String text() {
        if (parts == null) return "";
        StringBuilder sb = new StringBuilder();
        for (A2aPart p : parts) {
            if (p != null && p.getText() != null) sb.append(p.getText());
        }
        return sb.toString();
    }
}
