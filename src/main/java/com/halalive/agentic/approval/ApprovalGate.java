/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.approval;

import java.util.concurrent.CompletableFuture;

/**
 * 审批闸门：框架与业务之间的抽象。
 *
 * <p>三种现成实现：</p>
 * <ul>
 *   <li>{@link InMemoryApprovalQueue} 后台队列（先挂起，等人 approve/reject）</li>
 *   <li>{@link #autoApprove()} 开发环境/低风险动作</li>
 *   <li>{@link #denyAll()} 关闭某类动作</li>
 * </ul>
 *
 * @author devon
 */
@FunctionalInterface
public interface ApprovalGate {

    /**
     * 发起审批并等待结论。实现可以是阻塞等人，也可以立即返回（自动通过）。
     * 超时请返回 {@link ApprovalDecision#EXPIRED}，不要抛异常。
     */
    CompletableFuture<ApprovalDecision> request(ApprovalRequest request);

    static ApprovalGate autoApprove() {
        return request -> CompletableFuture.completedFuture(ApprovalDecision.APPROVED);
    }

    static ApprovalGate denyAll() {
        return request -> CompletableFuture.completedFuture(ApprovalDecision.REJECTED);
    }
}
