/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作流共享状态：输入 + 各节点产出。
 *
 * <p>并发安全：节点可能并行执行，读写都走 ConcurrentHashMap。
 * 语义上只允许「读上游、写自己」，跨节点写同一 key 是设计错误。</p>
 *
 * @author devon
 */
public final class WorkflowState {

    /** 条件不满足的节点写这个标记，下游据此跳过。 */
    public static final Object SKIP = new Object() {
        @Override
        public String toString() {
            return "SKIPPED";
        }
    };

    private final Map<String, Object> input;
    private final Map<String, Object> results = new ConcurrentHashMap<>();
    private final Map<String, String> errors = new ConcurrentHashMap<>();

    public WorkflowState(Map<String, Object> input) {
        this.input = input == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(input));
    }

    public Map<String, Object> input() {
        return input;
    }

    public Object input(String key) {
        return input.get(key);
    }

    public <T> T input(String key, Class<T> type) {
        Object v = input.get(key);
        return type.isInstance(v) ? type.cast(v) : null;
    }

    public WorkflowState put(String nodeId, Object value) {
        if (nodeId != null) {
            results.put(nodeId, value);
        }
        return this;
    }

    public Object get(String nodeId) {
        return results.get(nodeId);
    }

    public <T> T get(String nodeId, Class<T> type) {
        Object v = results.get(nodeId);
        return type.isInstance(v) ? type.cast(v) : null;
    }

    public Optional<Object> find(String nodeId) {
        return Optional.ofNullable(results.get(nodeId));
    }

    public void error(String nodeId, String message) {
        errors.put(nodeId, message);
    }

    public boolean isSkipped(String nodeId) {
        return results.get(nodeId) == SKIP;
    }

    public Map<String, String> errors() {
        return Collections.unmodifiableMap(errors);
    }

    public Map<String, Object> results() {
        return Collections.unmodifiableMap(results);
    }
}
