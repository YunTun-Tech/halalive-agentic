/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.a2a;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 标准协议④：A2A（Agent2Agent）AgentCard —— 智能体对外能力声明（{@code /.well-known/agent.json} 的形状）。
 *
 * <p>替代历史遗留的 {@code agent.AgentCard}（已标 {@code @Deprecated}，仅兼容既有代码）。</p>
 *
 * @author devon
 */
@Data
@Builder
public class A2aAgentCard {

    private String name;
    private String description;
    /** 该智能体的 A2A endpoint（JSON-RPC 入口 URL）。 */
    private String url;
    private String version;
    private Provider provider;
    private Capabilities capabilities;
    @Builder.Default
    private List<String> defaultInputModes = List.of("text");
    @Builder.Default
    private List<String> defaultOutputModes = List.of("text");
    @Builder.Default
    private List<Skill> skills = List.of();
    private Map<String, Object> metadata;

    @Data
    @Builder
    public static class Provider {
        private String organization;
        private String url;
    }

    @Data
    @Builder
    public static class Capabilities {
        private boolean streaming;
        private boolean pushNotifications;
        private boolean stateTransitionHistory;
    }

    @Data
    @Builder
    public static class Skill {
        private String id;
        private String name;
        private String description;
        @Builder.Default
        private Set<String> tags = Set.of();
        @Builder.Default
        private List<String> examples = List.of();
        @Builder.Default
        private List<String> inputModes = List.of("text");
        @Builder.Default
        private List<String> outputModes = List.of("text");
    }
}
