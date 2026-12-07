/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.approval;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 审批队列（单进程）：发起后挂起，后台页面 approve/reject 后继续。
 *
 * <pre>
 * InMemoryApprovalQueue queue = new InMemoryApprovalQueue();
 * // 1) 引擎发起：queue.request(req) 返回未完成的 Future
 * // 2) 后台列出：queue.pending() → 运营点通过 → queue.approve(id)
 * // 3) Future 完成，引擎继续；若超时 → queue.expire(id)
 * </pre>
 *
 * <p>生产替换成持久化实现（审批表 + 轮询/事件），接口不变。</p>
 *
 * @author devon
 */
public final class InMemoryApprovalQueue implements ApprovalGate {

    /** 一条挂起中的审批。 */
    public record Pending(ApprovalRequest request, long createdAt) {
    }

    private final Map<String, CompletableFuture<ApprovalDecision>> futures = new ConcurrentHashMap<>();
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    @Override
    public CompletableFuture<ApprovalDecision> request(ApprovalRequest request) {
        CompletableFuture<ApprovalDecision> future = new CompletableFuture<>();
        futures.put(request.id(), future);
        pending.put(request.id(), new Pending(request, System.currentTimeMillis()));
        future.whenComplete((d, e) -> {
            pending.remove(request.id());
            futures.remove(request.id());
        });
        return future;
    }

    public boolean approve(String id) {
        return complete(id, ApprovalDecision.APPROVED);
    }

    public boolean reject(String id) {
        return complete(id, ApprovalDecision.REJECTED);
    }

    public boolean expire(String id) {
        return complete(id, ApprovalDecision.EXPIRED);
    }

    public List<Pending> pending() {
        return new ArrayList<>(pending.values());
    }

    public Optional<Pending> find(String id) {
        return Optional.ofNullable(pending.get(id));
    }

    public int size() {
        return pending.size();
    }

    private boolean complete(String id, ApprovalDecision decision) {
        CompletableFuture<ApprovalDecision> f = futures.get(id);
        if (f == null) {
            return false;
        }
        return f.complete(decision);
    }
}
