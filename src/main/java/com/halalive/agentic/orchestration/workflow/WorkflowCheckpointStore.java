/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.util.Map;

/**
 * 工作流检查点：记录每个已成功节点的产出，进程重启后可跳过已完成步骤。
 *
 * <p>实现可以是内存（单机测试）、MySQL（workflow_run / node_state 两表）、Redis（TTL 短期续跑）。</p>
 *
 * @author devon
 */
public interface WorkflowCheckpointStore {

    void save(String workflowId, String nodeId, Object value);

    /** @return 已完成的节点产出（nodeId → value） */
    Map<String, Object> load(String workflowId);

    void clear(String workflowId);
}
