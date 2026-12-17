/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.event.AgentEvent;
import com.halalive.agentic.event.AgentEventBus;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.AgentStreamSink;
import com.halalive.agentic.orchestration.StreamingAgentEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 轨迹装饰器：包任意 AgentEngine，整轮结束后落一条轨迹 + 根 span + 生命周期事件。
 *
 * <p>与 MeteredEngine 的分工：指标回答"快不快、有没有错"，
 * 轨迹回答"这一轮到底发生了什么"——两者可以同时套。</p>
 *
 * @author devon
 */
public final class TracingEngine implements AgentEngine, StreamingAgentEngine {

    private final AgentEngine delegate;
    private final TraceRecorder recorder;
    private final String agentId;
    private final String mode;
    private final SpanRecorder spanRecorder;
    private final TraceSampler sampler;
    private final AgentEventBus eventBus;
    private final DetailRecorder detailRecorder;
    private final boolean detailEnabled;

    /** 明细采集强制开关（放在 AgentContext.extensions 里，回放/复盘时由调用方塞入）。 */
    public static final String DETAIL_FORCE_KEY = "agentic.trace.detailForce";

    public TracingEngine(AgentEngine delegate, TraceRecorder recorder, String agentId, String mode) {
        this(delegate, recorder, agentId, mode, SpanRecorder.noop(), TraceSampler.always(), null, null, false);
    }

    public TracingEngine(AgentEngine delegate, TraceRecorder recorder, String agentId, String mode,
                         SpanRecorder spanRecorder, TraceSampler sampler, AgentEventBus eventBus) {
        this(delegate, recorder, agentId, mode, spanRecorder, sampler, eventBus, null, false);
    }

    public TracingEngine(AgentEngine delegate, TraceRecorder recorder, String agentId, String mode,
                         SpanRecorder spanRecorder, TraceSampler sampler, AgentEventBus eventBus,
                         DetailRecorder detailRecorder, boolean detailEnabled) {
        this.delegate = delegate;
        this.recorder = recorder == null ? TraceRecorder.noop() : recorder;
        this.agentId = agentId;
        this.mode = mode;
        this.spanRecorder = spanRecorder == null ? SpanRecorder.noop() : spanRecorder;
        this.sampler = sampler == null ? TraceSampler.always() : sampler;
        this.eventBus = eventBus;
        this.detailRecorder = detailRecorder == null ? DetailRecorder.noop() : detailRecorder;
        this.detailEnabled = detailEnabled;
    }

    @Override
    public CompletableFuture<AgentResult> execute(Agent agent, AgentContext ctx) {
        return wrap(agent, ctx, false, null);
    }

    @Override
    public CompletableFuture<AgentResult> executeStream(Agent agent, AgentContext ctx, AgentStreamSink sink) {
        return wrap(agent, ctx, true, sink);
    }

    private CompletableFuture<AgentResult> wrap(Agent agent, AgentContext ctx, boolean stream, AgentStreamSink sink) {
        long t0 = System.currentTimeMillis();
        String input = text(ctx);
        String sessionId = sessionId(ctx);
        TraceScope prev = TraceScope.current();
        String traceId;
        if (prev != null) {
            traceId = prev.traceId();
        } else if (ctx != null && ctx.getTaskId() != null) {
            // taskId 是业务任务号（同一 campaign/批任务会反复执行多次），每次执行必须有唯一的 traceId；
            // 直接用 taskId 会让同一任务的多条执行共用 trace_id，列表 key 冲突、点开把多次执行揉成一棵树。
            traceId = ctx.getTaskId() + "#" + UUID.randomUUID().toString().substring(0, 8);
        } else {
            traceId = UUID.randomUUID().toString();
        }
        boolean forceDetail = false;
        if (ctx != null && ctx.getExtensions() != null) {
            forceDetail = Boolean.TRUE.equals(ctx.getExtensions().get(DETAIL_FORCE_KEY));
        }
        TraceScope scope = TraceScope.start(traceId, spanRecorder, sampler.sample(traceId),
                detailRecorder, TraceDetailSwitch.isEnabled(detailEnabled) || forceDetail);
        try {
            if (ctx != null) {
                Map<String, Object> ext = ctx.getExtensions() == null
                        ? new LinkedHashMap<>() : new LinkedHashMap<>(ctx.getExtensions());
                ext.put(TraceScope.EXT_KEY, scope);
                ctx.setExtensions(ext);
            }
        } catch (RuntimeException ignored) {
        }
        SpanHandle root = scope.startRoot(TraceSpan.Kind.RUN, "agent.run." + agentId);
        if (agentId != null) {
            root.attr("agent.type", agentId);
        }
        CompletableFuture<AgentResult> future;
        try {
            future = (stream && delegate instanceof StreamingAgentEngine s)
                    ? s.executeStream(agent, ctx, sink)
                    : delegate.execute(agent, ctx);
        } catch (RuntimeException e) {
            root.error(e);
            root.close();
            TraceScope.attach(prev);
            record(null, input, sessionId, t0, e);
            throw e;
        }
        TraceScope.attach(prev);
        return future.whenComplete((result, error) -> {
            TraceScope insidePrev = TraceScope.current();
            TraceScope.attach(scope);
            try {
                if (error != null) {
                    root.error(rootCause(error));
                    publish("agent.run.failed", traceId, sessionId, error);
                } else {
                    if (result != null && result.getOutput() != null) {
                        Object p = result.getOutput().get("promptTokens");
                        Object c = result.getOutput().get("completionTokens");
                        root.tokens(p instanceof Number n ? n.longValue() : 0,
                                c instanceof Number n ? n.longValue() : 0);
                    }
                    if (result != null && !result.isSuccess()) {
                        root.error(result.getMessage());
                    }
                    try {
                        Map<String, Object> detail = new LinkedHashMap<>();
                        detail.put("input", input == null ? "" : input);
                        detail.put("output", result == null || result.getMessage() == null ? "" : result.getMessage());
                        detail.put("success", result != null && result.isSuccess());
                        detail.put("outputMap", result == null || result.getOutput() == null ? Map.of() : result.getOutput());
                        root.detail(detail);
                    } catch (RuntimeException ignored) {
                    }
                    publish("agent.run.completed", traceId, sessionId, null);
                }
            } catch (RuntimeException ignored) {
            } finally {
                try {
                    root.close();
                } catch (RuntimeException ignored) {
                }
                record(error == null ? result : null, input, sessionId, t0, error);
                TraceScope.attach(insidePrev);
            }
        });
    }

    public AgentEngine delegate() {
        return delegate;
    }

    private void publish(String topic, String traceId, String sessionId, Throwable error) {
        if (eventBus == null) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("traceId", traceId);
            payload.put("success", error == null);
            AgentEvent event = AgentEvent.builder()
                    .topic(topic)
                    .agentId(agentId)
                    .sessionId(sessionId)
                    .payload(payload)
                    .build();
            eventBus.publish(event);
        } catch (RuntimeException ignored) {
        }
    }

    private static Throwable rootCause(Throwable error) {
        Throwable cur = error;
        while (cur instanceof CompletionException && cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur;
    }

    private void record(AgentResult result, String input, String sessionId, long t0, Throwable error) {
        try {
            List<AgentTrace.ToolCallTrace> tools = new ArrayList<>();
            int steps = 0;
            long prompt = 0;
            long completion = 0;
            String output = "";
            boolean success = false;
            String message = null;

            if (result != null) {
                success = result.isSuccess();
                output = result.getMessage() == null ? "" : result.getMessage();
                message = result.isSuccess() ? null : result.getMessage();
                if (result.getToolCalls() != null) {
                    for (AgentResult.ToolCallRecord c : result.getToolCalls()) {
                        tools.add(new AgentTrace.ToolCallTrace(c.getToolName(), c.isSuccess(), c.getErrorMessage()));
                    }
                }
                if (result.getOutput() != null) {
                    steps = intOf(result.getOutput().get("steps"));
                    prompt = longOf(result.getOutput().get("promptTokens"));
                    completion = longOf(result.getOutput().get("completionTokens"));
                }
            } else {
                message = error == null ? "unknown" : String.valueOf(error.getMessage());
            }

            recorder.record(new AgentTrace(
                    UUID.randomUUID().toString(), agentId, mode, sessionId, input, output,
                    steps, List.copyOf(tools), prompt, completion, success, message,
                    t0, System.currentTimeMillis() - t0));
        } catch (RuntimeException ignored) {
            // 轨迹失败不影响执行
        }
    }

    private String text(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }

    private String sessionId(AgentContext ctx) {
        return ctx == null || ctx.getSession() == null || ctx.getSession().getId() == null
                ? null : String.valueOf(ctx.getSession().getId());
    }

    private int intOf(Object v) {
        return v instanceof Number n ? n.intValue() : 0;
    }

    private long longOf(Object v) {
        return v instanceof Number n ? n.longValue() : 0L;
    }
}
