/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.llm;

import com.halalive.agentic.capability.ToolDefinition;

import java.util.List;
import java.util.Map;

/**
 * 模型调用抽象：只描述「一次对话补全」，不绑定供应商。
 *
 * <p>实现放在下游模块（OpenAI / 通义 / vLLM / 本地 Ollama），框架只依赖这个接口，
 * 因此 ReAct 循环可以用脚本化模型做单元测试，不需要真实网络。</p>
 *
 * @author devon
 */
public interface LlmClient {

    /**
     * 一条消息。role: system / user / assistant / tool。
     *
     * <p>function calling 需要两个额外字段：assistant 消息带 toolCalls，
     * tool 消息带 toolCallId 与请求一一对应——少了它，真实供应商会 400。</p>
     */
    record Message(String role, String content, String toolCallId, List<ToolCall> toolCalls) {

        public Message(String role, String content) {
            this(role, content, null, List.of());
        }

        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }

    /** 模型请求的一次工具调用。 */
    record ToolCall(String id, String name, Map<String, Object> arguments) {
    }

    /** 请求：模型名 + 消息 + 可用工具 + 温度。 */
    record ChatRequest(String model, List<Message> messages, List<ToolDefinition> tools, double temperature) {
    }

    /** 响应：要么给最终回答，要么给工具调用（可多个）。 */
    record ChatResponse(String content, List<ToolCall> toolCalls,
                        int promptTokens, int completionTokens) {

        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }

    ChatResponse complete(ChatRequest request);

    /**
     * 把请求里的模型名解析成实际落库/计费用的模型名（例如蓝图写 "default" 时由实现方映射到真实模型）。
     * 默认原样返回；用于 trace span 的 model 属性与明细里的 model 字段。
     */
    default String resolveModel(String requestedModel) {
        return requestedModel;
    }

    /**
     * 流式补全：边到边推。
     *
     * <p>默认实现退化为一次性调用（先 onDelta 再 onComplete），
     * 因此不支持的供应商也能被上层统一调用。</p>
     */
    default ChatResponse completeStream(ChatRequest request, StreamListener listener) {
        ChatResponse response = complete(request);
        if (response != null && response.content() != null && !response.content().isEmpty()) {
            listener.onDelta(response.content());
        }
        listener.onComplete(response);
        return response;
    }

    /** 流式回调。 */
    interface StreamListener {

        default void onDelta(String token) {
        }

        default void onComplete(ChatResponse response) {
        }

        default void onError(Throwable error) {
        }
    }
}
