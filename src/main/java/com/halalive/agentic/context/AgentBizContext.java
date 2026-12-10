/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.context;

import com.halalive.agentic.agent.AgentContext;

import java.util.Map;

/**
 * 把「这次智能体运行归到哪个业务段」从调度方一路带到模型调用线程。
 *
 * <p>背景：引擎（ReAct 等）在独立线程池上跑，调度线程上的 ThreadLocal 不会跟过去，
 * 所以业务侧把归属塞进 {@link AgentContext#getExtensions()}（键 {@link #EXT_MODULE}/{@link #EXT_REF}），
 * 引擎在跑起来时 {@link #fromExtensions(AgentContext)} 落到本线程，下游计量（halalive-text 的
 * BizContext 适配层）再从这里读。</p>
 */
public final class AgentBizContext {

    public static final String EXT_MODULE = "bizModule";
    public static final String EXT_REF = "bizRef";

    private static final ThreadLocal<String[]> HOLDER = new ThreadLocal<>();

    private AgentBizContext() {
    }

    public static void set(String module, String ref) {
        HOLDER.set(new String[]{module, ref});
    }

    public static String module() {
        String[] s = HOLDER.get();
        return s == null ? null : s[0];
    }

    public static String ref() {
        String[] s = HOLDER.get();
        return s == null ? null : s[1];
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 从 {@link AgentContext#getExtensions()} 读 bizModule/bizRef；没有 bizModule 则不设置（保持原上下文）。 */
    public static void fromExtensions(AgentContext ctx) {
        Map<String, Object> ext = ctx == null ? null : ctx.getExtensions();
        if (ext == null) {
            return;
        }
        Object m = ext.get(EXT_MODULE);
        if (m == null) {
            return;
        }
        Object r = ext.get(EXT_REF);
        set(String.valueOf(m), r == null ? null : String.valueOf(r));
    }
}
