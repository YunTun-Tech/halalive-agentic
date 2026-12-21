/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.toolcall;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolRegistry;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.EngineSupport;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import com.halalive.agentic.protocol.ProtocolLog;

/**
 * Tool Calling / Function Calling 模式：模型直接给工具调用，执行后一次收口。
 *
 * <p>与 ReAct 的区别：</p>
 * <ul>
 *   <li>ReAct 是「想—做—看—再想」的循环，步数不定；</li>
 *   <li>Function Calling 是「一次决定调哪些工具 → 执行 → 汇总」，轮数固定（默认 2）。</li>
 * </ul>
 *
 * <p>适用：意图明确、工具确定的场景（查订单、查库存、查物流），
 * 比 ReAct 快、便宜、可控。</p>
 *
 * @author devon
 */
public final class ToolCallEngine implements AgentEngine {

    private final FunctionCallingModel llm;
    private final SessionMemoryBridge memoryBridge;
    private final int maxRounds;
    private final double temperature;
    private final long toolTimeoutMs;
    private final ExecutorService pool;

    public ToolCallEngine(FunctionCallingModel llm) {
        this(llm, null, 2, 0.0, 15_000);
    }

    public ToolCallEngine(FunctionCallingModel llm, SessionMemoryBridge memoryBridge, int maxRounds,
                          double temperature, long toolTimeoutMs) {
        this.llm = llm;
        this.memoryBridge = memoryBridge;
        this.maxRounds = maxRounds <= 0 ? 2 : maxRounds;
        this.temperature = temperature;
        this.toolTimeoutMs = toolTimeoutMs <= 0 ? 15_000 : toolTimeoutMs;
        this.pool = EngineSupport.pool("agent-toolcall", 4);
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        return CompletableFuture.supplyAsync(() -> {
            com.halalive.agentic.trace.TraceScope scope = com.halalive.agentic.trace.TraceScope.from(ctx);
            com.halalive.agentic.trace.TraceScope prev = com.halalive.agentic.trace.TraceScope.current();
            com.halalive.agentic.trace.TraceScope.attach(scope);
            try {
                return run(agent, ctx);
            } finally {
                com.halalive.agentic.trace.TraceScope.attach(prev);
            }
        }, pool);
    }

    private AgentResult run(Agent agent, AgentContext ctx) {
        Instant startedAt = Instant.now();
        Session session = ctx == null ? null : ctx.getSession();
        String userText = EngineSupport.userText(ctx);
        String memory = EngineSupport.enter(memoryBridge, session, userText);

        String system = agent.getInstructions() == null ? "" : agent.getInstructions();
        if (!memory.isBlank()) {
            system = system + "\n\n" + memory;
        }

        List<FunctionCallingModel.Message> messages = new ArrayList<>();
        messages.add(new FunctionCallingModel.Message("system", system));
        messages.add(new FunctionCallingModel.Message("user", userText));

        ToolRegistry registry = ctx != null && ctx.getToolRegistry() != null
                ? ctx.getToolRegistry() : new DefaultToolRegistry();
        List<ToolDefinition> tools = registry.listAll().stream().map(Tool::getResolvedDefinition).toList();

        List<AgentResult.ToolCallRecord> records = new ArrayList<>();
        String answer = null;
        int rounds = 0;
        int promptTokens = 0;
        int completionTokens = 0;

        for (; rounds < maxRounds; rounds++) {
            com.halalive.agentic.trace.TraceScope traceScope = com.halalive.agentic.trace.TraceScope.current();
            com.halalive.agentic.trace.SpanHandle stepSpan = traceScope == null ? null
                    : traceScope.start(com.halalive.agentic.trace.TraceSpan.Kind.STEP, "toolcall.step." + (rounds + 1));
            try {
            FunctionCallingModel.ChatResponse resp = llm.complete(
                    new FunctionCallingModel.ChatRequest(agent.getModel(), List.copyOf(messages), tools, temperature));
            if (resp == null) {
                break;
            }
            promptTokens += resp.promptTokens();
            completionTokens += resp.completionTokens();
            if (!resp.hasToolCalls()) {
                answer = resp.content() == null ? "" : resp.content();
                break;
            }
            messages.add(new FunctionCallingModel.Message("assistant", resp.content(), null, resp.toolCalls()));
            for (FunctionCallingModel.ToolCall call : resp.toolCalls()) {
                ToolResult result = invoke(registry, call, session, ctx == null ? null : ctx.getTaskId());
                records.add(AgentResult.ToolCallRecord.builder()
                        .toolName(call.name()).arguments(call.arguments()).result(result.getData())
                        .success(result.isSuccess()).errorMessage(result.getErrorMessage())
                        .calledAt(Instant.now()).build());
                messages.add(new FunctionCallingModel.Message("tool", observation(result), call.id(), List.of()));
            }
            } finally {
                if (stepSpan != null) {
                    stepSpan.close();
                }
            }
        }

        if (answer == null) {
            answer = "工具调用达到轮数上限（" + maxRounds + "）";
        }
        EngineSupport.exit(memoryBridge, session, userText, answer);

        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("answer", answer);
        output.put("rounds", rounds + 1);
        output.put("toolCalls", records.size());
        output.put("promptTokens", promptTokens);
        output.put("completionTokens", completionTokens);
        output.put("totalTokens", promptTokens + completionTokens);
        return AgentResult.builder()
                .success(true)
                .message(answer)
                .output(output)
                .toolCalls(records)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    private ToolResult invoke(ToolRegistry registry, FunctionCallingModel.ToolCall call, Session session, String taskId) {
        com.halalive.agentic.trace.TraceScope traceScope = com.halalive.agentic.trace.TraceScope.current();
        com.halalive.agentic.trace.SpanHandle toolSpan = traceScope == null ? null
                : traceScope.start(com.halalive.agentic.trace.TraceSpan.Kind.TOOL, "tool." + call.name());
        if (toolSpan != null) {
            String toolProtocol = registry.get(call.name())
                    .map(t -> ProtocolLog.protocolOf(t.getDefinition()))
                    .orElse(ProtocolLog.TOOL_CALLING);
            toolSpan.attr("protocol", toolProtocol).attr("gen_ai.protocol", toolProtocol);
            toolSpan.attr("gen_ai.tool.name", call.name());
            if (call.arguments() != null) {
                toolSpan.attr("tool.args_summary",
                        com.halalive.agentic.trace.Redactor.summary(String.valueOf(call.arguments()), 256));
            }
        }
        try {
            ToolResult result = invokeInner(registry, call, session, taskId);
            if (toolSpan != null && !result.isSuccess()) {
                toolSpan.error(result.getErrorMessage());
            }
            if (toolSpan != null) {
                java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("arguments", call.arguments());
                java.util.Map<String, Object> r = new java.util.LinkedHashMap<>();
                r.put("success", result.isSuccess());
                r.put("data", result.getData());
                r.put("error", result.getErrorMessage());
                d.put("result", r);
                toolSpan.detail(d);
            }
            return result;
        } catch (RuntimeException e) {
            if (toolSpan != null) {
                toolSpan.error(e);
                java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("arguments", call.arguments());
                d.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
                toolSpan.detail(d);
            }
            throw e;
        } finally {
            if (toolSpan != null) {
                toolSpan.close();
            }
        }
    }

    private ToolResult invokeInner(ToolRegistry registry, FunctionCallingModel.ToolCall call, Session session, String taskId) {
        Optional<Tool> tool = registry.get(call.name());
        if (tool.isEmpty()) {
            return ToolResult.builder().invocationId(call.id()).success(false)
                    .errorMessage("tool not found: " + call.name()).build();
        }
        try {
            return tool.get().execute(ToolInput.builder()
                            .invocationId(call.id())
                            .arguments(call.arguments())
                            .sessionId(session == null || session.getId() == null ? taskId : session.getId().toString())
                            .build())
                    .orTimeout(toolTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .join();
        } catch (RuntimeException e) {
            return ToolResult.builder().invocationId(call.id()).success(false)
                    .errorMessage(String.valueOf(e.getMessage())).build();
        }
    }

    private String observation(ToolResult r) {
        if (!r.isSuccess()) {
            return "error: " + r.getErrorMessage();
        }
        return r.getData() == null ? "ok" : String.valueOf(r.getData());
    }

    public void shutdown() {
        pool.shutdownNow();
    }
}
