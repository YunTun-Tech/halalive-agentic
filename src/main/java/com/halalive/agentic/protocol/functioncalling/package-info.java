/*
 * Copyright (c) 2026 HalaLive.
 */

/**
 * 标准协议①：模型侧 function calling / tool calling 调用协议。
 *
 * <ul>
 *   <li>{@link com.halalive.agentic.protocol.functioncalling.FunctionCallingModel}：标准接口（补全 + tool_calls）</li>
 *   <li>{@link com.halalive.agentic.protocol.functioncalling.ToolCallingMode}：原生 tools / 文本模拟 能力声明</li>
 *   <li>{@link com.halalive.agentic.protocol.functioncalling.ToolCallTextCodec}：文本模拟工具调用的渲染 + 解析</li>
 *   <li>{@link com.halalive.agentic.protocol.functioncalling.ToolCallJsonRepair}：工具调用 JSON 的轻量语法修复</li>
 *   <li>{@link com.halalive.agentic.protocol.functioncalling.PromptFunctionCallingModel}：文本模拟供应商的标准适配骨架</li>
 * </ul>
 *
 * <p>新供应商：原生 tools 的直接实现 {@code FunctionCallingModel}；纯文本的把
 * {@code TextGenerationService.generate(...)} 包进 {@code PromptFunctionCallingModel.invoke(...)} 一行即可。
 * 历史拷贝（宿主模块 {@code TextLlmClient}）已标 {@code @Deprecated}，新代码不要再复制。</p>
 */
package com.halalive.agentic.protocol.functioncalling;
