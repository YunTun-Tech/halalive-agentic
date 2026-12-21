/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.react;

import com.halalive.trace.GlobalTracing;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.StreamingAgentEngine;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.context.ContextAssembler;
import com.halalive.agentic.context.ContextBudget;
import com.halalive.agentic.approval.ApprovalDecision;
import com.halalive.agentic.approval.ApprovalGate;
import com.halalive.agentic.approval.ApprovalRequest;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.context.AgentBizContext;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolRegistry;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.halalive.agentic.protocol.ProtocolLog;

/**
 * ReAct 执行引擎：思考 → 调工具 → 看观察结果 → 再思考，直到给出最终回答或到步数上限。
 *
 * <p>一轮循环：</p>
 * <pre>
 * system(instructions + 记忆块) + user(输入)
 *   → llm.complete(...)
 *   → 有 toolCalls？ 执行 → 追加 tool 观察 → 继续
 *   → 无 toolCalls？ 收敛为最终回答
 * </pre>
 *
 * <p>三个硬约束：</p>
 * <ul>
 *   <li>步数上限（默认 8）——防止模型自我循环烧钱；</li>
 *   <li>工具失败不中断——把错误当观察结果回灌，模型自己决定重试或换路；</li>
 *   <li>未知工具不崩——回灌 "tool not found"，并记录在 ToolCallRecord。</li>
 * </ul>
 *
 * <p>记忆集成是可选的：传入 {@link SessionMemoryBridge} 且 context 里有 Session 时，
 * 循环前注入记忆块、循环后写回会话并抽取经验。</p>
 *
 * @author devon
 */
public final class ReActEngine implements AgentEngine, StreamingAgentEngine {

    private static final Logger log = LoggerFactory.getLogger(ReActEngine.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final FunctionCallingModel llm;
    private final SessionMemoryBridge memoryBridge;
    private final ExecutorService executor;
    private final int maxSteps;
    private final double temperature;
    private final long toolTimeoutMs;
    private final ApprovalGate approvalGate;
    private final ContextAssembler contextAssembler;

    public ReActEngine(FunctionCallingModel llm) {
        this(llm, null, 8, 0.2, 30_000, null);
    }

    public ReActEngine(FunctionCallingModel llm, SessionMemoryBridge memoryBridge, int maxSteps,
                       double temperature, long toolTimeoutMs) {
        this(llm, memoryBridge, maxSteps, temperature, toolTimeoutMs, null);
    }

    /**
     * @param approvalGate 工具 requireApproval 时的闸门；为 null 时默认拒绝（安全优先）
     */
    public ReActEngine(FunctionCallingModel llm, SessionMemoryBridge memoryBridge, int maxSteps,
                       double temperature, long toolTimeoutMs, ApprovalGate approvalGate) {
        this(llm, memoryBridge, maxSteps, temperature, toolTimeoutMs, approvalGate, ContextBudget.defaults());
    }

    public ReActEngine(FunctionCallingModel llm, SessionMemoryBridge memoryBridge, int maxSteps,
                       double temperature, long toolTimeoutMs, ApprovalGate approvalGate,
                       ContextBudget contextBudget) {
        this.llm = llm;
        this.memoryBridge = memoryBridge;
        this.maxSteps = maxSteps <= 0 ? 8 : maxSteps;
        this.temperature = temperature;
        this.toolTimeoutMs = toolTimeoutMs <= 0 ? 30_000 : toolTimeoutMs;
        this.approvalGate = approvalGate;
        this.contextAssembler = new ContextAssembler(contextBudget);
        this.executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "agent-react-" + System.nanoTime() % 1000);
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        // 调度线程上的 traceId（客户 ID / requestId）要显式带进 agent-react-* 线程池，
        // 否则 MDC 是 ThreadLocal，池里一条都带不上，日志无法按业务 ID 串
        final String parentTrace = GlobalTracing.getTraceId();
        return CompletableFuture.supplyAsync(() -> runWithTrace(agent, ctx, null, parentTrace), executor);
    }

    /** 流式：token 边到边推，工具事件单独回调；返回 Future 在整轮结束完成。 */
    @Override
    public CompletableFuture<AgentResult> executeStream(Agent agent, AgentContext ctx, AgentStreamSink sink) {
        final String parentTrace = GlobalTracing.getTraceId();
        return CompletableFuture.supplyAsync(() -> runWithTrace(agent, ctx, sink, parentTrace), executor);
    }

    /** 在池线程上建/还原 traceId 上下文：优先父线程 traceId，没有就用 extensions 里的 bizRef。 */
    private AgentResult runWithTrace(Agent agent, AgentContext ctx, AgentStreamSink sink, String parentTrace) {
        final String original = GlobalTracing.getTraceId();
        String wanted = (parentTrace == null || parentTrace.isEmpty()) ? bizRefOf(ctx) : parentTrace;
        if (wanted != null && !wanted.isEmpty()) {
            GlobalTracing.setTraceId(wanted);
        }
        com.halalive.agentic.trace.TraceScope traceScope = com.halalive.agentic.trace.TraceScope.from(ctx);
        com.halalive.agentic.trace.TraceScope prevScope = com.halalive.agentic.trace.TraceScope.current();
        com.halalive.agentic.trace.TraceScope.attach(traceScope);
        try {
            return run(agent, ctx, sink);
        } finally {
            com.halalive.agentic.trace.TraceScope.attach(prevScope);
            if (original == null || original.isEmpty()) {
                GlobalTracing.remove();
            } else {
                GlobalTracing.setTraceId(original);
            }
        }
    }

    private static String bizRefOf(AgentContext ctx) {
        try {
            Map<String, Object> ext = ctx == null ? null : ctx.getExtensions();
            if (ext == null) {
                return null;
            }
            Object ref = ext.get(AgentBizContext.EXT_REF);
            return ref == null ? null : String.valueOf(ref);
        } catch (Exception e) {
            return null;
        }
    }

    private AgentResult run(Agent agent, AgentContext ctx, AgentStreamSink sink) {
        AgentBizContext.fromExtensions(ctx);
        try {
            return runInner(agent, ctx, sink);
        } catch (RuntimeException e) {
            log.error("[CS-CHAIN] hop=REACT-ERR sid={} err={}", sidOf(ctx), e.toString(), e);
            throw e;
        } finally {
            AgentBizContext.clear();
        }
    }

    private static String sidOf(AgentContext ctx) {
        Session s = ctx == null ? null : ctx.getSession();
        return s == null || s.getId() == null ? "-" : String.valueOf(s.getId());
    }

    private AgentResult runInner(Agent agent, AgentContext ctx, AgentStreamSink sink) {
        Instant startedAt = Instant.now();
        Session session = ctx == null ? null : ctx.getSession();
        String userText = userText(ctx);

        String memoryBlock = "";
        if (memoryBridge != null && session != null) {
            try {
                memoryBlock = memoryBridge.beforeTurn(session, userText);
            } catch (RuntimeException ignored) {
                memoryBlock = "";   // 记忆不可用不阻断对话
            }
        }

        // 历史 + 记忆 + 当前输入按预算装配，避免长会话超窗
        ContextAssembler.Assembled assembled = contextAssembler.assemble(
                systemPrompt(agent, memoryBlock), history(session), userText);
        List<FunctionCallingModel.Message> messages = new ArrayList<>(assembled.messages());

        ToolRegistry registry = registry(ctx);
        List<ToolDefinition> tools = registry.listAll().stream()
                .map(Tool::getResolvedDefinition)
                .toList();

        log.info("[CS-CHAIN] hop=REACT-START sid={} textChars={} historyMsgs={} maxSteps={} tools={} toolTimeoutMs={}",
                sidOf(ctx), userText.length(), history(session).size(), maxSteps, tools.size(), toolTimeoutMs);

        List<AgentResult.ToolCallRecord> records = new ArrayList<>();
        String answer = null;
        int steps = 0;
        int promptTokens = 0;
        int completionTokens = 0;

        for (; steps < maxSteps; steps++) {
            com.halalive.agentic.trace.TraceScope traceScope = com.halalive.agentic.trace.TraceScope.current();
            com.halalive.agentic.trace.SpanHandle stepSpan = traceScope == null ? null
                    : traceScope.start(com.halalive.agentic.trace.TraceSpan.Kind.STEP, "react.step." + (steps + 1));
            try {
            FunctionCallingModel.ChatRequest request = new FunctionCallingModel.ChatRequest(
                    agent.getModel(), List.copyOf(messages), tools, temperature);
            com.halalive.agentic.observe.AgentPromptLog.logRequest(agent.getId(), sidOf(ctx), steps + 1, request);
            long llmStart = System.currentTimeMillis();
            FunctionCallingModel.ChatResponse resp;
            com.halalive.agentic.observe.AgentPromptLog.setCurrentAgent(agent.getId());
            try {
                resp = sink == null
                        ? llm.complete(request)
                        : llm.completeStream(request, new FunctionCallingModel.StreamListener() {
                            @Override
                            public void onDelta(String token) {
                                sink.onToken(token);
                            }
                        });
            } finally {
                com.halalive.agentic.observe.AgentPromptLog.clearCurrentAgent();
            }
            long llmMs = System.currentTimeMillis() - llmStart;
            com.halalive.agentic.observe.AgentPromptLog.logResponse(agent.getId(), sidOf(ctx), steps + 1, llmMs, resp);
            if (resp == null) {
                log.error("[CS-CHAIN] hop=REACT-ERR sid={} reason=模型无响应 step={} llmMs={}",
                        sidOf(ctx), steps + 1, llmMs);
                return fail("模型无响应", startedAt, records);
            }
            log.info("[CS-CHAIN] hop=LLM-RESP step={} sid={} llmMs={} promptTokens={} completionTokens={} contentChars={} toolCalls={}",
                    steps + 1, sidOf(ctx), llmMs, resp.promptTokens(), resp.completionTokens(),
                    resp.content() == null ? 0 : resp.content().length(),
                    resp.toolCalls() == null ? 0 : resp.toolCalls().size());
            promptTokens += resp.promptTokens();
            completionTokens += resp.completionTokens();
            if (!resp.hasToolCalls()) {
                answer = resp.content() == null ? "" : resp.content();
                break;
            }
            messages.add(new FunctionCallingModel.Message("assistant", resp.content(), null, resp.toolCalls()));
            for (FunctionCallingModel.ToolCall call : resp.toolCalls()) {
                if (sink != null) {
                    sink.onToolCall(call.name(), call.arguments());
                }
                ToolResult result = invoke(registry, call, agent, session, ctx == null ? null : ctx.getTaskId());
                if (sink != null) {
                    sink.onToolResult(call.name(), result.isSuccess(), result.getData());
                }
                records.add(toRecord(call, result));
                messages.add(contextAssembler.clip(
                        new FunctionCallingModel.Message("tool", observation(call, result), call.id(), List.of())));
            }
            // 业务侧的结束时机：每轮工具跑完问一次，CONTINUE 才继续
            Object rawCondition = ctx.getExtensions() == null ? null
                    : ctx.getExtensions().get(com.halalive.agentic.orchestration.StopCondition.KEY);
            if (rawCondition instanceof com.halalive.agentic.orchestration.StopCondition condition) {
                com.halalive.agentic.orchestration.StopCondition.Decision decision = condition.evaluate(
                        new com.halalive.agentic.orchestration.StopCondition.Progress(
                                steps + 1, maxSteps, List.copyOf(records), ctx.getInput()));
                if (decision != null
                        && decision.verdict() != com.halalive.agentic.orchestration.StopCondition.Verdict.CONTINUE) {
                    answer = "[stop:" + decision.verdict() + "] "
                            + (decision.reason() == null ? "" : decision.reason());
                    break;
                }
            }
            } finally {
                if (stepSpan != null) {
                    stepSpan.close();
                }
            }
        }

        if (answer == null) {
            answer = "达到最大步数（" + maxSteps + "），未收敛为最终回答";
        }

        if (memoryBridge != null && session != null) {
            try {
                session.addMessage(Session.Message.builder().role("user").content(userText)
                        .timestamp(Instant.now()).build());
                session.addMessage(Session.Message.builder().role("assistant").content(answer)
                        .timestamp(Instant.now()).build());
                memoryBridge.afterTurn(session);
            } catch (RuntimeException ignored) {
                // 记忆写入失败不影响回复
            }
        }

        Instant done = Instant.now();
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("answer", answer);
        output.put("steps", steps + 1);
        output.put("toolCalls", records.size());
        output.put("promptTokens", promptTokens);
        output.put("completionTokens", completionTokens);
        output.put("totalTokens", promptTokens + completionTokens);

        log.info("[CS-CHAIN] hop=REACT-END sid={} steps={} toolCalls={} tokens={} answerChars={} totalMs={}",
                sidOf(ctx), steps + 1, records.size(), promptTokens + completionTokens,
                answer.length(), done.toEpochMilli() - startedAt.toEpochMilli());

        AgentResult result = AgentResult.builder()
                .success(true)
                .message(answer)
                .output(output)
                .toolCalls(records)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
        com.halalive.agentic.observe.AgentPromptLog.logFinal(agent.getId(), sidOf(ctx), result);
        if (sink != null) {
            sink.onFinish(result);
        }
        return result;
    }

    private ToolResult invoke(ToolRegistry registry, FunctionCallingModel.ToolCall call, Agent agent, Session session, String taskId) {
        long t0 = System.currentTimeMillis();
        String sid = session == null || session.getId() == null ? "-" : String.valueOf(session.getId());
        log.info("[CS-CHAIN] hop=TOOL-START sid={} tool={} argsChars={}",
                sid, call.name(), String.valueOf(call.arguments()).length());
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
            ToolResult result = invokeInner(registry, call, agent, session, taskId, t0);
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
            log.info("[CS-CHAIN] hop=TOOL-END sid={} tool={} ok={} ms={} err={}",
                    sid, call.name(), result.isSuccess(), System.currentTimeMillis() - t0,
                    result.getErrorMessage());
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

    private ToolResult invokeInner(ToolRegistry registry, FunctionCallingModel.ToolCall call, Agent agent,
                                   Session session, String taskId, long t0) {
        Optional<Tool> tool = registry.get(call.name());
        if (tool.isEmpty()) {
            return ToolResult.builder()
                    .invocationId(call.id())
                    .success(false)
                    .errorMessage("tool not found: " + call.name())
                    .durationMs(0)
                    .build();
        }
        if (tool.get().getResolvedDefinition().isRequiresApproval()) {
            ApprovalGate gate = approvalGate == null ? ApprovalGate.denyAll() : approvalGate;
            ApprovalDecision decision = gate.request(ApprovalRequest.of(
                    agent.getId() == null ? "agent" : agent.getId().toString(),
                    call.name(), call.arguments(), "工具 " + call.name() + " 需要人工审批")).join();
            if (decision != ApprovalDecision.APPROVED) {
                return ToolResult.builder()
                        .invocationId(call.id())
                        .success(false)
                        .errorMessage("approval " + decision + ": " + call.name())
                        .durationMs(System.currentTimeMillis() - t0)
                        .build();
            }
        }
        try {
            ToolInput input = ToolInput.builder()
                    .invocationId(call.id())
                    .arguments(call.arguments())
                    .agentId(agent.getId() == null ? null : agent.getId().toString())
                    .sessionId(session == null || session.getId() == null ? taskId : session.getId().toString())
                    .build();
            return tool.get().execute(input)
                    .orTimeout(toolTimeoutMs, TimeUnit.MILLISECONDS)
                    .join();
        } catch (RuntimeException e) {
            return ToolResult.builder()
                    .invocationId(call.id())
                    .success(false)
                    .errorMessage(String.valueOf(e.getMessage()))
                    .durationMs(System.currentTimeMillis() - t0)
                    .build();
        }
    }

    private AgentResult.ToolCallRecord toRecord(FunctionCallingModel.ToolCall call, ToolResult result) {
        return AgentResult.ToolCallRecord.builder()
                .toolName(call.name())
                .arguments(call.arguments())
                .result(result.getData())
                .success(result.isSuccess())
                .errorMessage(result.getErrorMessage())
                .calledAt(Instant.now())
                .build();
    }

    /** 观察结果回灌给模型：成功给数据，失败给错误，便于自我修正。 */
    private String observation(FunctionCallingModel.ToolCall call, ToolResult result) {
        if (result.isSuccess()) {
            Object data = result.getData();
            if (data == null) {
                return "ok";
            }
            if (data instanceof String s) {
                return s;
            }
            try {
                return MAPPER.writeValueAsString(data);
            } catch (Exception e) {
                return String.valueOf(data);
            }
        }
        return "error: " + result.getErrorMessage();
    }

    private ToolRegistry registry(AgentContext ctx) {
        if (ctx != null && ctx.getToolRegistry() != null) {
            return ctx.getToolRegistry();
        }
        return new DefaultToolRegistry();
    }

    private String userText(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }

    /** Session.history → FunctionCallingModel.Message（不含当前轮，当前轮由装配器追加）。 */
    private List<FunctionCallingModel.Message> history(Session session) {
        if (session == null || session.getHistory() == null) {
            return List.of();
        }
        List<FunctionCallingModel.Message> out = new ArrayList<>();
        for (Session.Message m : session.getHistory()) {
            if (m.getContent() == null || m.getRole() == null) {
                continue;
            }
            out.add(new FunctionCallingModel.Message(m.getRole(), m.getContent()));
        }
        return out;
    }

    private String systemPrompt(Agent agent, String memoryBlock) {
        String base = agent.getInstructions() == null ? "" : agent.getInstructions();
        return memoryBlock == null || memoryBlock.isBlank() ? base : base + "\n\n" + memoryBlock;
    }

    private AgentResult fail(String message, Instant startedAt, List<AgentResult.ToolCallRecord> records) {
        Instant done = Instant.now();
        return AgentResult.builder()
                .success(false)
                .message(message)
                .toolCalls(records)
                .startedAt(startedAt)
                .completedAt(done)
                .durationMs(done.toEpochMilli() - startedAt.toEpochMilli())
                .build();
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
