/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.functioncalling;

import com.halalive.agentic.capability.ToolDefinition;

import java.util.List;
import java.util.Map;

/**
 * 标准协议①：function calling / tool calling 的模型侧契约 —— 只描述「一次对话补全 + 工具调用」，
 * 不绑定供应商，也不依赖任何业务/计费模块。
 *
 * <p>实现放在下游模块：{@code OpenAiLlmClient}（原生 tools，{@link ToolCallingMode#NATIVE_TOOLS}）、
 * 各业务模块的 halalive-text 绑定（继承 {@link PromptFunctionCallingModel}，{@link ToolCallingMode#PROMPT_EMULATED}）。
 * 框架编排引擎（ReAct / ToolCall / Plan / Reflection）只依赖本接口，所以可以用脚本化模型做单元测试。</p>
 *
 * <p>历史位置 {@code orchestration.llm.LlmClient} 已标 {@code @Deprecated} 并继承本接口，仅作兼容别名，
 * 新增代码一律引用本接口。</p>
 *
 * @author devon
 */
public interface FunctionCallingModel {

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
     * 本实现走哪种工具调用方式（原生 tools / 文本模拟）。默认按原生 tools，
     * 文本模拟实现（{@link PromptFunctionCallingModel}）覆盖为 {@link ToolCallingMode#PROMPT_EMULATED}。
     */
    default ToolCallingMode callingMode() {
        return ToolCallingMode.NATIVE_TOOLS;
    }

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
