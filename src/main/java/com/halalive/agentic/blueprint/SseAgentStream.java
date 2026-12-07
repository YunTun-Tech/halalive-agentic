/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.agent.AgentResult;
import com.halalive.agentic.orchestration.react.AgentStreamSink;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 把智能体事件转成 SSE 帧，供 Web 层直接写回前端。
 *
 * <pre>
 * SseAgentStream sse = new SseAgentStream(line -&gt; emitter.send(line));
 * agent.chatStream(session, text, sse);
 * emitter.complete();
 * </pre>
 *
 * <p>帧格式（每帧一条 {@code data:}，前端按 type 分发）：</p>
 * <pre>
 * data: {"type":"token","text":"你"}
 * data: {"type":"tool_call","name":"order_status","arguments":{...}}
 * data: {"type":"tool_result","name":"order_status","success":true}
 * data: {"type":"finish","answer":"...","steps":2,"tokens":57}
 * data: {"type":"error","message":"..."}
 * </pre>
 *
 * @author devon
 */
public final class SseAgentStream implements AgentStreamSink {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Consumer<String> sender;

    public SseAgentStream(Consumer<String> sender) {
        this.sender = sender;
    }

    @Override
    public void onToken(String delta) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "token");
        event.put("text", delta);
        send(event);
    }

    @Override
    public void onToolCall(String name, Map<String, Object> arguments) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "tool_call");
        event.put("name", name);
        event.put("arguments", arguments);
        send(event);
    }

    @Override
    public void onToolResult(String name, boolean success, Object data) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "tool_result");
        event.put("name", name);
        event.put("success", success);
        send(event);
    }

    @Override
    public void onFinish(AgentResult result) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "finish");
        event.put("answer", result.getMessage());
        if (result.getOutput() != null) {
            event.put("steps", result.getOutput().get("steps"));
            event.put("tokens", result.getOutput().get("totalTokens"));
        }
        send(event);
    }

    @Override
    public void onError(Throwable error) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "error");
        event.put("message", error == null ? "unknown" : String.valueOf(error.getMessage()));
        send(event);
    }

    private void send(Map<String, Object> event) {
        try {
            sender.accept("data: " + MAPPER.writeValueAsString(event) + "\n\n");
        } catch (Exception e) {
            // 发送失败不打断执行：客户端断开是常态
        }
    }
}
