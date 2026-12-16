/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import com.halalive.agentic.agent.AgentContext;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * 一次执行的追踪作用域：traceId + 当前 span 栈 + 采样开关 + 出口。
 *
 * <p>跨线程：TraceScope 实例通过 AgentContext.extensions(EXT_KEY) 传给引擎，
 * 池线程入口调用 {@link #attach(TraceScope)}，finally 调 {@link #detach()} 或还原上一个。</p>
 */
public final class TraceScope {

    public static final String EXT_KEY = "agentic.traceScope";
    private static final ThreadLocal<TraceScope> CURRENT = new ThreadLocal<>();

    private final String traceId;
    private final SpanRecorder recorder;
    private final boolean sampled;
    private final ThreadLocal<Deque<String>> spanStack = ThreadLocal.withInitial(ArrayDeque::new);
    private volatile String rootSpanId;

    private TraceScope(String traceId, SpanRecorder recorder, boolean sampled) {
        this.traceId = traceId == null || traceId.isBlank() ? UUID.randomUUID().toString() : traceId;
        this.recorder = recorder == null ? SpanRecorder.noop() : recorder;
        this.sampled = sampled;
    }

    /** 新建并在当前线程激活。结束时调用方负责 restore（见 TracingEngine）。 */
    public static TraceScope start(String traceId, SpanRecorder recorder, boolean sampled) {
        TraceScope scope = new TraceScope(traceId, recorder, sampled);
        CURRENT.set(scope);
        return scope;
    }

    public static TraceScope current() {
        return CURRENT.get();
    }

    public static void attach(TraceScope scope) {
        if (scope == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(scope);
        }
    }

    public static void detach() {
        CURRENT.remove();
    }

    public static TraceScope from(AgentContext ctx) {
        if (ctx == null || ctx.getExtensions() == null) {
            return null;
        }
        Object v = ctx.getExtensions().get(EXT_KEY);
        return v instanceof TraceScope s ? s : null;
    }

    /** 供线程池包装使用：在子线程里 attach 本 scope 执行 body，finally 还原。 */
    public <T> T callInScope(Callable<T> body) throws Exception {
        TraceScope prev = CURRENT.get();
        CURRENT.set(this);
        try {
            return body.call();
        } finally {
            if (prev == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(prev);
            }
        }
    }

    public String traceId() {
        return traceId;
    }

    public boolean sampled() {
        return sampled;
    }

    /** 开一个子 span：parent = 当前栈顶；栈空时回落根 span（跨线程场景）。 */
    public SpanHandle start(TraceSpan.Kind kind, String name) {
        Deque<String> stack = spanStack.get();
        String parent = stack.peek();
        if (parent == null) {
            parent = rootSpanId;
        }
        String spanId = newId();
        stack.push(spanId);
        return new SpanHandle(this, spanId, parent, kind, name);
    }

    /** 开根 span：根是后续子 span 的 parent。 */
    public SpanHandle startRoot(TraceSpan.Kind kind, String name) {
        String spanId = newId();
        this.rootSpanId = spanId;
        Deque<String> stack = spanStack.get();
        stack.push(spanId);
        return new SpanHandle(this, spanId, null, kind, name);
    }

    void finish(SpanHandle handle) {
        Deque<String> stack = spanStack.get();
        if (handle.spanIdOf().equals(stack.peek())) {
            stack.pop();
        } else {
            stack.remove(handle.spanIdOf());
        }
        try {
            TraceSpan span = handle.toSpan(traceId, System.currentTimeMillis());
            // 头部采样 + 尾部错误必留
            if (sampled || span.isError()) {
                recorder.record(span);
            }
        } catch (RuntimeException ignored) {
            // 轨迹失败不影响执行
        }
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
