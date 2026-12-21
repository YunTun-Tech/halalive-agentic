# 智能体四类标准协议接口（halalive-agentic）

> 口径：协议与标准接口只存在 `com.halalive.agentic.protocol` 一处；历史重复/旧位置标 `@Deprecated` 保留不删（兼容现有），
> 新增代码一律指向 `protocol.*`。版本 0.1.47 起生效（本次未抬版本号）。

## 1. 四类协议一览

| 协议 | 标准包 | 标准接口 / 类型 | 现有实现 | 历史遗留（@Deprecated，不删） |
|---|---|---|---|---|
| ① Function calling（模型侧） | `protocol.functioncalling` | `FunctionCallingModel`（Message / ToolCall / ChatRequest / ChatResponse / StreamListener）、`ToolCallingMode`、`ToolCallTextCodec`、`ToolCallJsonRepair`、`PromptFunctionCallingModel` | `OpenAiLlmClient`（NATIVE_TOOLS）；宿主 `TextLlmClient` 重写为 `PromptFunctionCallingModel` 子类（PROMPT_EMULATED） | `orchestration.llm.LlmClient`（空别名接口，继承标准）；admin / smart-scanner 的 `TextLlmClient`、`ToolCallJsonRepair` 拷贝 |
| ② Tool calling（工具侧） | `protocol.toolcalling` | 沿用 `capability.Tool` / `ToolDefinition` / `ToolRegistry` / `ToolInput` / `ToolResult`；新增 `ToolSource`（外部工具来源 SPI） | 本地 `@AgenticTool` + `ToolAutoRegistration`；MCP 走 `McpToolSource` | `ToolDefinition.parameters` / `ParameterDef`（→ 标准 `inputSchemaJson` JSON Schema） |
| ③ MCP（外部工具服务器） | `protocol.mcp` | `McpTransport`、`McpClient`、`McpTool`、`McpToolSource`、`McpServerConfig`、`McpToolInfo`、`McpCallResult`、`McpException` | 仅接口（待实现 stdio / HTTP transport） | 无 |
| ④ A2A（智能体间协议） | `protocol.a2a` | `A2aAgentCard`（含 Skill / Capabilities / Provider）、`A2aMessage`、`A2aPart`、`A2aTask`、`A2aTaskState`、`A2aClient`（出站）、`A2aAgentExecutor`（入站） | 仅接口（待实现 HTTP JSON-RPC 端点） | `agent.AgentCard`（仿 ADK 的旧卡片） |

## 2. 各协议要点

### ① function calling（`protocol.functioncalling`）

- 模型契约：`FunctionCallingModel.complete(ChatRequest)` 返回 `ChatResponse(content, toolCalls, tokens)`。
  引擎（`ReActEngine` / `ToolCallEngine` / `PlanExecuteEngine` / `ReflectionEngine` / `SelfConsistencyEngine`）与
  `AgentDispatcher` / `BusinessAgent` / `EngineFactory` 的参数类型都已切到 `FunctionCallingModel`。
- 能力声明：`callingMode()` 返回 `NATIVE_TOOLS`（默认，请求帧直传 `tools`）或 `PROMPT_EMULATED`（工具清单渲染进 prompt）。
- 纯文本供应商适配：继承 `PromptFunctionCallingModel`，只实现
  `protected Completion invoke(Invocation inv)`（拿到 model / systemPrompt / userInput / maxTokens / withTools 返回 content + tokens）；
  render → 解析 → 纠错重试（1 次）→ 解析失败原文落盘（`logs/protocol-toolcall-fail.log`，可用 `-Dagentic.llm.toolcall-fail-dir` 改目录）
  全部由基类负责。构造参数决定 `toolCallMaxTokens` / `retryMaxTokens`（默认 16384 / 16384；扫描端可用 4096 / 16384）。
- 解析器：`ToolCallTextCodec.renderTools / extractToolCallBlocks / parseToolCalls / looksLikeToolCallAttempt`，
  JSON 语法修复 `ToolCallJsonRepair.repair`。

### ② tool calling（`protocol.toolcalling`）

- 定义：`ToolDefinition.inputSchemaJson`（JSON Schema，与 OpenAI tools / Anthropic / MCP 同格式）为标准；
  `parameters` 列表已 `@Deprecated`，`OpenAiLlmClient` 与 `ToolCallTextCodec` 在其为空时会回退读兼容。
- 外部工具来源：实现 `ToolSource`（`name()` / `discover()` / `registerInto(ToolRegistry)`），与本地工具同走
  `ToolGovernor` / `ApprovalGate` / trace。
- 编排：`ExecutionMode.TOOL_CALLING` → `ToolCallEngine`；多步推理 → `ExecutionMode.REACT` → `ReActEngine`。

### ③ MCP（`protocol.mcp`）

- 传输：`McpTransport.request(method, params)` 返回 JSON-RPC `result`（stdio 子进程 / HTTP 两种实现）。
- 客户端：`initialize`、`tools/list`、`tools/call`（`name` + `arguments`），可选 `resources/list|read`、`prompts/list`。
- 桥接：`McpTool` 把 `McpToolInfo` 映射为 `ToolDefinition`（inputSchemaJson 直落、tags = `mcp` + `mcp:<server>`），
  `execute` 调 `tools/call` 映射成 `ToolResult`；`McpToolSource` 整体注册进 `ToolRegistry`。
- 配置：`McpServerConfig`（name / transport=STDIO|HTTP / command+args+env / url+headers / timeoutMs / enabled）。

### ④ A2A（`protocol.a2a`）

- 发现与能力：`A2aAgentCard`（name / description / url / version / provider / capabilities(streaming, pushNotifications,
  stateTransitionHistory) / defaultInputModes / defaultOutputModes / skills）。对应 `GET {baseUrl}/.well-known/agent.json`。
- 消息与任务：`A2aMessage`（messageId / taskId / contextId / role / parts / metadata）+ `A2aPart`（text / file / data）；
  `A2aTask`（id / contextId / state / statusMessage / artifacts / metadata），状态 `A2aTaskState`
  （SUBMITTED / WORKING / INPUT_REQUIRED / COMPLETED / CANCELED / FAILED / REJECTED / AUTH_REQUIRED / UNKNOWN）。
- 出站：`A2aClient.resolveAgentCard / sendMessage(message/send) / getTask(tasks/get) / cancelTask(tasks/cancel)`。
- 入站：`A2aAgentExecutor.agentCard / handleMessage / getTask / cancelTask`，内部转 `AgentDispatcher` 执行。

## 3. 迁移与兼容规则

1. 新增供应商/适配器：实现 `protocol.*` 的标准接口，不再复制 `TextLlmClient` 那套（render + parse + retry）。
2. 老代码不强制改：`LlmClient`、`agent.AgentCard`、`ToolDefinition.parameters` 与宿主两份拷贝都保留可编译（有 deprecation warning）。
3. 因 `LlmClient` 的嵌套 record 已迁到 `FunctionCallingModel`，下游模块**必须重新编译**（旧字节码引用
   `LlmClient$ChatRequest` 会 `NoClassDefFoundError`），禁止只换 jar 不重编。

## 4. 追踪 / 度量 / 可观察

### 4.1 独立底层日志（protocol.log，四类协议打在一起）

- logger 名固定 `com.halalive.agentic.protocol`（`ProtocolLog.LOGGER_NAME`），四类协议**同写一个文件**：
  - admin-starter：`${log.path}/biz/protocol.log`（滚动 `${log.path}/biz/protocol/protocol-*.log`），`additivity=false` → STDOUT + PROTOCOL_FILE + ERROR_FILE，格式 `${LOG_PATTERN}`（含 `%X{traceId}` 列）；
  - app-starter：`${log.path}/protocol.log`（滚动 `${log.path}/protocol/protocol-*.log`），`additivity=false` → STDOUT + PROTOCOL_FILE + ERROR_FILE，格式 `${LOG_PATTERN}`。
- 每行结构：`[protocol=<协议>] <单行 JSON>`。JSON 顶层统一含 `protocol` / `op` / `traceId` / `request` / `response`（视情况）/ `elapsed_ms` / `outcome`；
  `traceId` 取 `TraceScope.traceId()`（无则 MDC `traceId`，再则 `-`）。
- 正文按该协议的规范格式序列化：

| 协议 | 规范格式 | 单行 JSON 示例（traceId 略） |
|---|---|---|
| `function_calling` | OpenAI `/v1/chat/completions` 帧：`request{model,messages[],tools[{type:"function",function:{name,description,parameters}}],tool_choice:"auto",temperature}`；`response{choices[{index,message{role,content,tool_calls[{id,type,function{name,arguments}}]},finish_reason}],usage{prompt_tokens,completion_tokens,total_tokens}}` | `[protocol=function_calling] {"protocol":"function_calling","op":"chat.completions","traceId":"camp#a1b2c3d4","mode":"native_tools","request":{"model":"deepseek-v4-flash","messages":[{"role":"user","content":"查 HACCP"}],"tools":[{"type":"function","function":{"name":"search_knowledge","parameters":{...}}}],"tool_choice":"auto"},"response":{"choices":[{"index":0,"message":{"role":"assistant","content":"","tool_calls":[{"id":"call_1","type":"function","function":{"name":"search_knowledge","arguments":"{\"q\":\"HACCP\"}"}}]},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}},"elapsed_ms":812,"outcome":"ok"}` |
| `tool_calling` | 本地工具帧：`request{tool,arguments}`；`response{success,data｜error}` | `[protocol=tool_calling] {"protocol":"tool_calling","op":"tool_call","traceId":"...","request":{"tool":"search_knowledge","arguments":{"q":"HACCP"}},"response":{"success":true,"data":"ok"},"elapsed_ms":35,"outcome":"ok"}` |
| `mcp` | MCP JSON-RPC 2.0：`request{jsonrpc:"2.0",id,method:"tools/call",params{name,arguments}}`；`response{jsonrpc:"2.0",id,result{content:[{type:"text",text}],isError}}`（request/response 同 id） | `[protocol=mcp] {"protocol":"mcp","op":"tools/call","traceId":"...","request":{"jsonrpc":"2.0","id":"mcp-1a2b3c4d","method":"tools/call","params":{"name":"get_price","arguments":{"sku":"A1"}}},"response":{"jsonrpc":"2.0","id":"mcp-1a2b3c4d","result":{"content":[{"type":"text","text":"12.5"}],"isError":false}},"elapsed_ms":120,"outcome":"ok"}` |
| `a2a` | A2A JSON-RPC 2.0：`request{jsonrpc:"2.0",id,method:"message/send"｜"tasks/get"｜"tasks/cancel",params}`；`response{jsonrpc:"2.0",id,result｜error}`；顶层 `remote` | `[protocol=a2a] {"protocol":"a2a","op":"message/send","traceId":"...","remote":"https://agent.example","request":{"jsonrpc":"2.0","id":"a2a-1a2b3c4d","method":"message/send","params":{"message":{"role":"user"}}},"response":{"jsonrpc":"2.0","id":"a2a-1a2b3c4d","result":{"id":"t-1","status":{"state":"COMPLETED"}}},"elapsed_ms":340,"outcome":"ok"}` |
| 告警 | 同 logger 的 WARN：`{protocol,level:"WARN",op,traceId,message}`（`tool_call_parse` / `corrective_retry` 等），同时进 error.log | `[protocol=function_calling] {"protocol":"function_calling","level":"WARN","op":"tool_call_parse","traceId":"...","message":"..."}` |

- 写入点（**每笔 LLM 调用都打**）：模型层 `PromptFunctionCallingModel.complete` / `OpenAiLlmClient.complete`、`completeStream`（原生与文本模拟，含直连引擎/裁判/客服，不依赖 BusinessAgent 包装）；历史/自定义 `LlmClient` 实现由 `TracingLlmClient` 兜底补打（对标准实现不重复打）；工具 `ObservedTool`（tool_calling/mcp，按 metadata `mcp.server` 归 mcp）；A2A `ProtocolLog.a2a`；告警 `ProtocolLog.warn`。
- 解析失败原文仍单独追加到 `logs/protocol-toolcall-fail.log`。

### 4.2 追踪（trace span 属性）

- LLM span（`TracingLlmClient`）：`protocol=function_calling`、`gen_ai.protocol=function_calling`、
  `gen_ai.tool_calling_mode=NATIVE_TOOLS|PROMPT_EMULATED`（原有 `gen_ai.request.*` / `gen_ai.usage.*` / `gen_ai.response.tool_call_count` 不变）。
- TOOL span（`ReActEngine` / `ToolCallEngine`）：`protocol=tool_calling|mcp`、`gen_ai.protocol=...`（按工具定义 metadata 判定，
  `mcp.server` → mcp）。

### 4.3 度量（MetricsSink，Prometheus 风格命名）

| 指标 | 标签 | 写入点 |
|---|---|---|
| `agent_protocol_llm_calls_total` | `protocol, mode, model, outcome` | `TracingLlmClient` |
| `agent_protocol_llm_ms` | `protocol, mode, model` | `TracingLlmClient` |
| `agent_protocol_tool_calls_total` | `protocol, tool, outcome` | `ObservedTool` |
| `agent_protocol_tool_ms` | `protocol, tool` | `ObservedTool` |

原有 `agent_run_total` / `agent_run_ms` / `agent_steps` / `agent_tool_calls`（`ExecutionMetrics`）不变；协议指标是新增的细分维度。
打点异常一律吞掉，不影响模型调用与工具执行。

## 5. 尚未实现（本次只落接口）

- MCP transport 实现（`StdioMcpTransport` / `HttpMcpTransport`）与按 `McpServerConfig` 自动装配。
- A2A HTTP 端点（`/.well-known/agent.json` + JSON-RPC）与 `HttpA2aClient`。
- admin 已切标准：`AgenticAutoConfiguration` 的模型 Bean 改为 `HalaliveTextFunctionCallingModel`（`PromptFunctionCallingModel` 子类），
  `admin.agentic.engine.TextLlmClient` / `ToolCallJsonRepair` 已标 `@Deprecated` 且 admin 主/测试代码不再引用；
  smart-scanner 那两份拷贝仍标 `@Deprecated` 待迁。
