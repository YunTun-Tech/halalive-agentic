/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存检查点：单进程续跑（测试、单机任务）。进程退出即丢。
 *
 * @author devon
 */
public final class InMemoryWorkflowCheckpointStore implements WorkflowCheckpointStore {

    private final Map<String, Map<String, Object>> runs = new ConcurrentHashMap<>();

    @Override
    public void save(String workflowId, String nodeId, Object value) {
        if (value == WorkflowState.SKIP) {
            return;   // 跳过的节点无需记录为已完成
        }
        runs.computeIfAbsent(workflowId, k -> new ConcurrentHashMap<>()).put(nodeId, value);
    }

    @Override
    public Map<String, Object> load(String workflowId) {
        Map<String, Object> done = runs.get(workflowId);
        return done == null ? Map.of() : new LinkedHashMap<>(done);
    }

    @Override
    public void clear(String workflowId) {
        runs.remove(workflowId);
    }

    public int runs() {
        return runs.size();
    }
}
