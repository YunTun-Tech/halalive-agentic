/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration;

import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.session.Session;
import com.halalive.agentic.session.SessionMemoryBridge;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 各执行模式共用的小工具：取用户输入、进入/退出记忆、建线程池。
 *
 * <p>放在模式包之上（而不是某个模式里），避免 plan 依赖 react、reflection 依赖 plan 这种乱向依赖。</p>
 *
 * @author devon
 */
public final class EngineSupport {

    private EngineSupport() {
    }

    public static String userText(AgentContext ctx) {
        if (ctx == null || ctx.getInput() == null) {
            return "";
        }
        Object v = ctx.getInput().getOrDefault("text", ctx.getInput().get("input"));
        return v == null ? "" : String.valueOf(v);
    }

    /** 取记忆并渲染；失败返回空串，绝不抛出。 */
    public static String enter(SessionMemoryBridge bridge, Session session, String text) {
        if (bridge == null || session == null) {
            return "";
        }
        try {
            String block = bridge.beforeTurn(session, text);
            return block == null ? "" : block;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 写回会话并抽取经验；失败静默。 */
    public static void exit(SessionMemoryBridge bridge, Session session, String userText, String answer) {
        if (bridge == null || session == null) {
            return;
        }
        try {
            session.addMessage(Session.Message.builder().role("user").content(userText)
                    .timestamp(Instant.now()).build());
            session.addMessage(Session.Message.builder().role("assistant").content(answer)
                    .timestamp(Instant.now()).build());
            bridge.afterTurn(session);
        } catch (RuntimeException ignored) {
            // 记忆失败不影响回复
        }
    }

    public static ExecutorService pool(String prefix, int threads) {
        return Executors.newFixedThreadPool(Math.max(1, threads), r -> {
            Thread t = new Thread(r, prefix + "-" + System.nanoTime() % 1000);
            t.setDaemon(true);
            return t;
        });
    }
}
