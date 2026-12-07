/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工作流定义：一组节点 + 是否快速失败。
 *
 * <p>构造时校验 DAG：依赖必须存在、不能成环。坏定义在启动期就报错，
 * 不要等到线上跑到一半才发现。</p>
 *
 * @author devon
 */
public final class WorkflowDefinition {

    private final String id;
    private final List<WorkflowNode> nodes;
    private final boolean failFast;

    public WorkflowDefinition(String id, List<WorkflowNode> nodes) {
        this(id, nodes, true);
    }

    public WorkflowDefinition(String id, List<WorkflowNode> nodes, boolean failFast) {
        this.id = id;
        this.nodes = List.copyOf(nodes);
        this.failFast = failFast;
        validate();
    }

    public String id() {
        return id;
    }

    public List<WorkflowNode> nodes() {
        return nodes;
    }

    public boolean failFast() {
        return failFast;
    }

    /** DAG 校验：未知依赖 / 重复 id / 环。 */
    private void validate() {
        Map<String, WorkflowNode> byId = new HashMap<>();
        for (WorkflowNode n : nodes) {
            if (byId.put(n.id(), n) != null) {
                throw new IllegalArgumentException("duplicate node id: " + n.id());
            }
        }
        for (WorkflowNode n : nodes) {
            for (String dep : n.dependsOn()) {
                if (!byId.containsKey(dep)) {
                    throw new IllegalArgumentException("unknown dependency '" + dep + "' of node " + n.id());
                }
            }
        }
        // 环检测：DFS 三色
        Set<String> visiting = new HashSet<>();
        Set<String> done = new HashSet<>();
        for (WorkflowNode n : nodes) {
            if (hasCycle(n, byId, visiting, done)) {
                throw new IllegalArgumentException("workflow has a cycle at node: " + n.id());
            }
        }
    }

    private boolean hasCycle(WorkflowNode node, Map<String, WorkflowNode> byId,
                             Set<String> visiting, Set<String> done) {
        if (done.contains(node.id())) {
            return false;
        }
        if (!visiting.add(node.id())) {
            return true;
        }
        for (String dep : node.dependsOn()) {
            if (hasCycle(byId.get(dep), byId, visiting, done)) {
                return true;
            }
        }
        visiting.remove(node.id());
        done.add(node.id());
        return false;
    }

    /** 拓扑序（诊断/日志用）。 */
    public List<String> topologicalOrder() {
        Map<String, WorkflowNode> byId = new HashMap<>();
        nodes.forEach(n -> byId.put(n.id(), n));
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, Set<String>> children = new HashMap<>();
        for (WorkflowNode n : nodes) {
            indegree.putIfAbsent(n.id(), 0);
            for (String dep : n.dependsOn()) {
                indegree.merge(n.id(), 1, Integer::sum);
                children.computeIfAbsent(dep, k -> new LinkedHashSet<>()).add(n.id());
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        indegree.forEach((k, v) -> {
            if (v == 0) {
                queue.add(k);
            }
        });
        List<String> order = new ArrayList<>();
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            order.add(cur);
            for (String child : children.getOrDefault(cur, Set.of())) {
                if (indegree.merge(child, -1, Integer::sum) == 0) {
                    queue.add(child);
                }
            }
        }
        return order;
    }
}
