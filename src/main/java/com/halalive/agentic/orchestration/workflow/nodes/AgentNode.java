/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.workflow.nodes;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.ToolRegistry;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.workflow.WorkflowNode;
import com.halalive.agentic.orchestration.workflow.WorkflowState;
import com.halalive.agentic.session.Session;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * 工作流里的智能体节点：把一个 Agent 跑成一步。
 *
 * <p>输入来自状态（默认取 {@code input} 里的 {@code text} 或上游节点同名 key），
 * 输出是 {@link AgentResult} 的 answer，写进状态供下游使用。</p>
 *
 * <pre>
 * AgentNode.of("draft", Set.of("research"), writerAgent, reactEngine,
 *              st -&gt; "基于这些资料写报价：" + st.get("research"))
 * </pre>
 *
 * @author devon
 */
public final class AgentNode implements WorkflowNode {

    private final String id;
    private final Set<String> dependsOn;
    private final Agent agent;
    private final AgentEngine engine;
    private final ToolRegistry tools;
    private final Function<WorkflowState, String> inputMapper;
    private final Duration timeout;

    private AgentNode(String id, Set<String> dependsOn, Agent agent, AgentEngine engine,
                      ToolRegistry tools, Function<WorkflowState, String> inputMapper, Duration timeout) {
        this.id = id;
        this.dependsOn = dependsOn == null ? Set.of() : dependsOn;
        this.agent = agent;
        this.engine = engine;
        this.tools = tools;
        this.inputMapper = inputMapper;
        this.timeout = timeout;
    }

    public static AgentNode of(String id, Set<String> dependsOn, Agent agent, AgentEngine engine) {
        return new AgentNode(id, dependsOn, agent, engine, null, st -> String.valueOf(st.input("text")), Duration.ofSeconds(120));
    }

    public static AgentNode of(String id, Set<String> dependsOn, Agent agent, AgentEngine engine,
                               Function<WorkflowState, String> inputMapper) {
        return new AgentNode(id, dependsOn, agent, engine, null, inputMapper, Duration.ofSeconds(120));
    }

    public static AgentNode of(String id, Set<String> dependsOn, Agent agent, AgentEngine engine,
                               ToolRegistry tools, Function<WorkflowState, String> inputMapper,
                               Duration timeout) {
        return new AgentNode(id, dependsOn, agent, engine, tools, inputMapper, timeout);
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
        return timeout;
    }

    @Override
    public CompletableFuture<Object> execute(WorkflowState state) {
        String text = inputMapper.apply(state);
        AgentContext.AgentContextBuilder builder = AgentContext.builder()
                .input(Map.of("text", text == null ? "" : text))
                .toolRegistry(tools);
        Object session = state.input("session");
        if (session instanceof Session s) {
            builder.session(s);
        }
        AgentContext ctx = builder.build();
        return engine.execute(agent, ctx).thenApply(AgentResult::getMessage);
    }
}
