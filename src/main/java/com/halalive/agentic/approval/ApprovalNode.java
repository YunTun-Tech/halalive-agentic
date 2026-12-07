/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.approval;

import com.halalive.agentic.orchestration.workflow.WorkflowNode;
import com.halalive.agentic.orchestration.workflow.WorkflowState;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * 工作流审批节点：先等人，通过了再执行被保护的子节点。
 *
 * <pre>
 * WorkflowNode send = ApprovalNode.of("send", Set.of("draft"), gate,
 *         st -&gt; ApprovalRequest.of("cs-agent", "send_email",
 *                 Map.of("body", st.get("draft")), "对外邮件需人工确认"),
 *         ToolNode.of("send", Set.of("draft"), mailTool));
 * </pre>
 *
 * @author devon
 */
public final class ApprovalNode implements WorkflowNode {

    private final String id;
    private final Set<String> dependsOn;
    private final ApprovalGate gate;
    private final Function<WorkflowState, ApprovalRequest> requestFactory;
    private final WorkflowNode delegate;
    private final Duration timeout;

    private ApprovalNode(String id, Set<String> dependsOn, ApprovalGate gate,
                         Function<WorkflowState, ApprovalRequest> requestFactory,
                         WorkflowNode delegate, Duration timeout) {
        this.id = id;
        this.dependsOn = dependsOn == null ? Set.of() : dependsOn;
        this.gate = gate;
        this.requestFactory = requestFactory;
        this.delegate = delegate;
        this.timeout = timeout;
    }

    public static ApprovalNode of(String id, Set<String> dependsOn, ApprovalGate gate,
                                  Function<WorkflowState, ApprovalRequest> requestFactory,
                                  WorkflowNode delegate) {
        return new ApprovalNode(id, dependsOn, gate, requestFactory, delegate, Duration.ofMinutes(30));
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
    public Duration timeout() {
        return timeout.plusSeconds(5);
    }

    @Override
    public CompletableFuture<Object> execute(WorkflowState state) {
        ApprovalRequest request = requestFactory.apply(state);
        return gate.request(request).thenCompose(decision -> {
            if (decision == ApprovalDecision.APPROVED) {
                return delegate.execute(state);
            }
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "审批未通过（" + decision + "）：" + request.reason()));
        });
    }
}
