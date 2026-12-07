/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import com.halalive.agentic.capability.Tool;

import java.util.List;

/**
 * 业务智能体的声明式档案：只描述「你是谁、用什么模式、连哪个空间」。
 *
 * <pre>
 * AgentBlueprint.builder()
 *     .id("cs-agent").model("qwen-max")
 *     .instructions("你是 HalaLive 客服……")
 *     .mode(ExecutionMode.REACT)
 *     .space("cs").tenantId(1)
 *     .tools(List.of(orderTool, faqTool))
 *     .build();
 * </pre>
 *
 * @author devon
 */
public record AgentBlueprint(String id,
                             String model,
                             String instructions,
                             ExecutionMode mode,
                             String space,
                             long tenantId,
                             List<Tool> tools,
                             ModeOptions options,
                             String displayName,
                             String description,
                             String category,
                             com.halalive.agentic.orchestration.StopCondition stopCondition) {

    public AgentBlueprint {
        tools = tools == null ? List.of() : List.copyOf(tools);
        options = options == null ? ModeOptions.defaults() : options;
        displayName = displayName == null || displayName.isBlank() ? id : displayName;
    }

    /** 兼容老构造：只给核心字段，展示信息按 id 兜底、结束时机按 maxSteps 兜底。 */
    public AgentBlueprint(String id, String model, String instructions, ExecutionMode mode,
                          String space, long tenantId, List<Tool> tools, ModeOptions options) {
        this(id, model, instructions, mode, space, tenantId, tools, options, null, null, null, null);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String id = "agent";
        private String model = "default";
        private String instructions = "";
        private ExecutionMode mode = ExecutionMode.REACT;
        private String space = "default";
        private long tenantId = 1;
        private List<Tool> tools = List.of();
        private ModeOptions options = ModeOptions.defaults();
        private String displayName;
        private String description;
        private String category;
        private com.halalive.agentic.orchestration.StopCondition stopCondition;

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder model(String model) {
            this.model = model;
            return this;
        }

        public Builder instructions(String instructions) {
            this.instructions = instructions;
            return this;
        }

        public Builder mode(ExecutionMode mode) {
            this.mode = mode;
            return this;
        }

        public Builder space(String space) {
            this.space = space;
            return this;
        }

        public Builder tenantId(long tenantId) {
            this.tenantId = tenantId;
            return this;
        }

        public Builder tools(List<Tool> tools) {
            this.tools = tools;
            return this;
        }

        public Builder options(ModeOptions options) {
            this.options = options;
            return this;
        }

        public Builder displayName(String displayName) {
            this.displayName = displayName;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder category(String category) {
            this.category = category;
            return this;
        }

        public Builder stopCondition(com.halalive.agentic.orchestration.StopCondition stopCondition) {
            this.stopCondition = stopCondition;
            return this;
        }

        public AgentBlueprint build() {
            return new AgentBlueprint(id, model, instructions, mode, space, tenantId, tools, options,
                    displayName, description, category, stopCondition);
        }
    }
}
