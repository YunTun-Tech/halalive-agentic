/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.toolcalling;

import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolEligibility;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.observe.MetricsSink;
import com.halalive.agentic.protocol.ProtocolLog;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 标准协议②的工具观测装饰器：在 ToolRegistry 里包一层，统一落
 * 「{@code protocol.log} 底层记录 + 指标」——所有引擎（ReAct / ToolCall / Workflow）共享，引擎本身不用重复打点。
 *
 * <p>协议归属：工具定义的 metadata 带 {@code mcp.server} → {@code mcp}，否则 {@code tool_calling}。
 * 指标名：</p>
 * <pre>
 * agent_protocol_tool_calls_total{protocol,tool,outcome}
 * agent_protocol_tool_ms{protocol,tool}
 * </pre>
 *
 * @author devon
 */
public final class ObservedTool implements Tool {

    private final Tool delegate;
    private final MetricsSink sink;
    private final String protocol;
    private final String toolName;

    public ObservedTool(Tool delegate, MetricsSink sink) {
        this.delegate = delegate;
        this.sink = sink;
        ToolDefinition def = delegate == null ? null : delegate.getDefinition();
        this.toolName = def == null || def.getName() == null ? "unknown" : def.getName();
        this.protocol = ProtocolLog.protocolOf(def);
    }

    public Tool delegate() {
        return delegate;
    }

    public String protocol() {
        return protocol;
    }

    @Override
    public ToolDefinition getDefinition() {
        return delegate.getDefinition();
    }

    /** 透传 @AgenticTool 注解补齐后的定义（否则 displayName/displayDescription 会丢）。 */
    @Override
    public ToolDefinition getResolvedDefinition() {
        return delegate.getResolvedDefinition();
    }

    @Override
    public ToolEligibility getEligibility() {
        return delegate.getEligibility();
    }

    @Override
    public CompletableFuture<ToolResult> execute(ToolInput input) {
        long t0 = System.currentTimeMillis();
        return delegate.execute(input).whenComplete((r, e) -> {
            long ms = System.currentTimeMillis() - t0;
            boolean ok = e == null && r != null && r.isSuccess();
            String err = e != null ? e.getMessage() : (r != null && !r.isSuccess() ? r.getErrorMessage() : null);
            ProtocolLog.tool(protocol, toolName, input == null ? null : input.getArguments(),
                    ok, r == null ? null : r.getData(), err, ms);
            observe(protocol, toolName, ok, ms);
        });
    }

    private void observe(String protocol, String tool, boolean ok, long ms) {
        if (sink == null) return;
        try {
            Map<String, String> tags = new LinkedHashMap<>();
            tags.put("protocol", protocol);
            tags.put("tool", tool);
            tags.put("outcome", ok ? "ok" : "error");
            sink.count("agent_protocol_tool_calls_total", tags, 1);
            Map<String, String> msTags = new LinkedHashMap<>();
            msTags.put("protocol", protocol);
            msTags.put("tool", tool);
            sink.observe("agent_protocol_tool_ms", msTags, ms);
        } catch (RuntimeException ignored) {
            // 指标失败不影响工具执行
        }
    }
}
