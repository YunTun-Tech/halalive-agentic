/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.functioncalling;

/**
 * 模型侧工具调用能力：同一个 {@link FunctionCallingModel} 契约有两种实现方式。
 *
 * <ul>
 *   <li>{@link #NATIVE_TOOLS}：供应商支持原生 {@code tools} / {@code tool_calls}（OpenAI 兼容、Anthropic 等），
 *       由 {@code OpenAiLlmClient} 这类实现直传 schema；</li>
 *   <li>{@link #PROMPT_EMULATED}：供应商只提供纯文本补全（halalive-text），
 *       由 {@link PromptFunctionCallingModel} 把工具 schema 渲染进 prompt 再解析 ```tool_call 块。</li>
 * </ul>
 *
 * <p>引擎/轨迹用它区分「这次调用有没有原生 tools 保障」，新增供应商按能力选一种即可，不再各写一份适配器。</p>
 *
 * @author devon
 */
public enum ToolCallingMode {

    /** 原生 function calling（请求帧直接带 tools / tool_choice）。 */
    NATIVE_TOOLS,

    /** 文本模拟工具调用（工具清单进 prompt，解析模型输出的 tool_call 文本块）。 */
    PROMPT_EMULATED
}
