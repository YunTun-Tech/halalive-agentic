/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 工作流节点：一个可执行步骤 + 它的依赖。
 *
 * <p>节点之间只靠 {@link WorkflowState} 传值，不直接互调——这样依赖关系是显式的，
 * 并行与重试才是安全的。</p>
 *
 * @author devon
 */
public interface WorkflowNode {

    String id();

    /** 依赖的节点 id；空集表示可立即执行。 */
    Set<String> dependsOn();

    CompletableFuture<Object> execute(WorkflowState state);

    default int maxRetries() {
        return 0;
    }

    default Duration timeout() {
        return Duration.ofSeconds(30);
    }

    /** 条件执行：返回 false 时节点不跑，状态里写 SKIP，下游可据此跳过。 */
    default boolean shouldRun(WorkflowState state) {
        return true;
    }

    /** 条件节点：不满足条件时跳过（不会失败）。 */
    static WorkflowNode conditional(String id, Set<String> dependsOn,
                                    Predicate<WorkflowState> runWhen,
                                    Function<WorkflowState, CompletableFuture<Object>> body) {
        return new WorkflowNode() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Set<String> dependsOn() {
                return dependsOn == null ? Set.of() : dependsOn;
            }

            @Override
            public boolean shouldRun(WorkflowState state) {
                return runWhen.test(state);
            }

            @Override
            public CompletableFuture<Object> execute(WorkflowState state) {
                return body.apply(state);
            }
        };
    }

    /** 便捷构造：普通函数式节点。 */
    static WorkflowNode of(String id, Set<String> dependsOn,
                           Function<WorkflowState, CompletableFuture<Object>> body) {
        return new WorkflowNode() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Set<String> dependsOn() {
                return dependsOn == null ? Set.of() : dependsOn;
            }

            @Override
            public CompletableFuture<Object> execute(WorkflowState state) {
                return body.apply(state);
            }
        };
    }

    /** 便捷构造：带重试。 */
    static WorkflowNode retryable(String id, Set<String> dependsOn, int maxRetries,
                                  Function<WorkflowState, CompletableFuture<Object>> body) {
        return new WorkflowNode() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public Set<String> dependsOn() {
                return dependsOn == null ? Set.of() : dependsOn;
            }

            @Override
            public CompletableFuture<Object> execute(WorkflowState state) {
                return body.apply(state);
            }

            @Override
            public int maxRetries() {
                return maxRetries;
            }
        };
    }
}
