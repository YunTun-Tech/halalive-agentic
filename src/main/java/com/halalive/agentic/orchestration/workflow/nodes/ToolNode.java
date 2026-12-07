/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow.nodes;

import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.orchestration.workflow.WorkflowNode;
import com.halalive.agentic.orchestration.workflow.WorkflowState;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * 工作流里的工具节点：直接调一个 Tool，不经过模型。
 *
 * <p>适合确定性步骤（查库、生成 PDF、发邮件），比让模型"决定调工具"更快更稳。</p>
 *
 * @author devon
 */
public final class ToolNode implements WorkflowNode {

    private final String id;
    private final Set<String> dependsOn;
    private final Tool tool;
    private final Function<WorkflowState, Map<String, Object>> argMapper;

    private ToolNode(String id, Set<String> dependsOn, Tool tool,
                     Function<WorkflowState, Map<String, Object>> argMapper) {
        this.id = id;
        this.dependsOn = dependsOn == null ? Set.of() : dependsOn;
        this.tool = tool;
        this.argMapper = argMapper;
    }

    public static ToolNode of(String id, Set<String> dependsOn, Tool tool) {
        return new ToolNode(id, dependsOn, tool, st -> Map.of());
    }

    public static ToolNode of(String id, Set<String> dependsOn, Tool tool,
                              Function<WorkflowState, Map<String, Object>> argMapper) {
        return new ToolNode(id, dependsOn, tool, argMapper);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Set<String> dependsOn() {
        return dependsOn;
    }

    @Override
    public CompletableFuture<Object> execute(WorkflowState state) {
        ToolInput input = ToolInput.builder()
                .invocationId(id + "-" + System.nanoTime())
                .arguments(argMapper.apply(state))
                .build();
        return tool.execute(input).thenApply(r -> {
            if (!r.isSuccess()) {
                throw new IllegalStateException("tool " + id + " failed: " + r.getErrorMessage());
            }
            return r.getData();
        });
    }
}
