/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.llm;

import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

/**
 * 历史位置（兼容别名）—— 标准接口在
 * {@link com.halalive.agentic.protocol.functioncalling.FunctionCallingModel}。
 *
 * <p>仅保留给存量实现（{@code implements LlmClient}）与存量引用继续编译；
 * 新增代码一律实现/引用 {@link FunctionCallingModel}，不要再引用本接口。
 * 嵌套类型（Message / ToolCall / ChatRequest / ChatResponse / StreamListener）继承自标准接口，
 * 所以 {@code LlmClient.ChatRequest} 这类老写法仍可用。</p>
 *
 * @deprecated 用 {@link com.halalive.agentic.protocol.functioncalling.FunctionCallingModel}；
 *             保留不删，兼容现有代码，新代码不要再引用。
 * @author devon
 */
@Deprecated
public interface LlmClient extends FunctionCallingModel {
}
