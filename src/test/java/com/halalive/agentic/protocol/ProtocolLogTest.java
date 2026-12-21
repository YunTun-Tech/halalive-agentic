package com.halalive.agentic.protocol;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;
import com.halalive.agentic.protocol.functioncalling.PromptFunctionCallingModel;
import com.halalive.agentic.trace.TracingLlmClient;
import java.util.concurrent.atomic.AtomicInteger;
import com.halalive.agentic.trace.TraceScope;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 协议底层日志：四类协议同一 logger（protocol.log）+ [protocol=...] 前缀 + traceId + 各协议规范 JSON 帧。
 */
class ProtocolLogTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode payload(ILoggingEvent e) throws Exception {
        String msg = e.getFormattedMessage();
        int i = msg.indexOf('{');
        assertTrue(i > 0, "line must have [protocol=..] prefix then JSON: " + msg);
        return M.readTree(msg.substring(i));
    }

    @Test
    void allFourProtocolsShareLoggerWithTraceIdAndCanonicalFrames() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ProtocolLog.LOGGER_NAME);
        ListAppender<ILoggingEvent> app = new ListAppender<>();
        app.start();
        logger.addAppender(app);
        TraceScope.start("task-1#run", null, true);
        try {
            // ① function_calling → OpenAI chat/completions 帧
            ToolDefinition tool = ToolDefinition.builder().name("search_knowledge").description("查知识库")
                    .inputSchemaJson("{\"type\":\"object\",\"properties\":{\"q\":{\"type\":\"string\"}}}").build();
            var req = new FunctionCallingModel.ChatRequest("deepseek-v4-flash",
                    List.of(new FunctionCallingModel.Message("user", "查 HACCP")), List.of(tool), 0.0);
            var resp = new FunctionCallingModel.ChatResponse("", List.of(
                    new FunctionCallingModel.ToolCall("call_1", "search_knowledge", Map.of("q", "HACCP"))), 10, 5);
            ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "native_tools", req, resp, "deepseek-v4-flash", 812, null);

            // ② tool_calling → 本地工具帧
            ProtocolLog.tool(ProtocolLog.TOOL_CALLING, "search_knowledge", Map.of("q", "HACCP"),
                    true, "ok", null, 35);

            // ③ mcp → JSON-RPC 2.0 tools/call 帧
            ProtocolLog.tool(ProtocolLog.MCP, "get_price", Map.of("sku", "A1"),
                    true, "12.5", null, 120);

            // ④ a2a → JSON-RPC 2.0 message/send 帧
            ProtocolLog.a2a("message/send", "https://agent.example", Map.of("message", Map.of("role", "user")),
                    Map.of("id", "t-1", "status", Map.of("state", "COMPLETED")), 340, "ok", null);

            assertEquals(4, app.list.size());
            for (ILoggingEvent e : app.list) {
                JsonNode n = payload(e);
                assertEquals("task-1#run", n.path("traceId").asText());
                assertEquals(ProtocolLog.LOGGER_NAME, e.getLoggerName());
            }

            JsonNode llm = payload(app.list.get(0));
            assertTrue(app.list.get(0).getFormattedMessage().startsWith("[protocol=function_calling] "));
            assertEquals("chat.completions", llm.path("op").asText());
            assertEquals("deepseek-v4-flash", llm.path("request").path("model").asText());
            assertEquals("auto", llm.path("request").path("tool_choice").asText());
            assertEquals("search_knowledge",
                    llm.path("request").path("tools").get(0).path("function").path("name").asText());
            assertEquals("tool_calls", llm.path("response").path("choices").get(0).path("finish_reason").asText());
            assertEquals("search_knowledge", llm.path("response").path("choices").get(0).path("message")
                    .path("tool_calls").get(0).path("function").path("name").asText());
            assertEquals(15, llm.path("response").path("usage").path("total_tokens").asInt());

            JsonNode local = payload(app.list.get(1));
            assertEquals("tool_calling", local.path("protocol").asText());
            assertEquals("search_knowledge", local.path("request").path("tool").asText());
            assertEquals("HACCP", local.path("request").path("arguments").path("q").asText());
            assertTrue(local.path("response").path("success").asBoolean());

            JsonNode mcp = payload(app.list.get(2));
            assertEquals("2.0", mcp.path("request").path("jsonrpc").asText());
            assertEquals("tools/call", mcp.path("request").path("method").asText());
            assertEquals("get_price", mcp.path("request").path("params").path("name").asText());
            assertEquals(mcp.path("request").path("id").asText(), mcp.path("response").path("id").asText());
            assertEquals("12.5", mcp.path("response").path("result").path("content").get(0).path("text").asText());
            assertFalse(mcp.path("response").path("result").path("isError").asBoolean());

            JsonNode a2a = payload(app.list.get(3));
            assertEquals("2.0", a2a.path("request").path("jsonrpc").asText());
            assertEquals("message/send", a2a.path("request").path("method").asText());
            assertEquals("https://agent.example", a2a.path("remote").asText());
            assertEquals("COMPLETED", a2a.path("response").path("result").path("status").path("state").asText());
        } finally {
            logger.detachAppender(app);
            TraceScope.attach(null);
        }
    }

    @Test
    void warnsWithTraceIdAndProtocolOfDetectsMcp() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ProtocolLog.LOGGER_NAME);
        ListAppender<ILoggingEvent> app = new ListAppender<>();
        app.start();
        logger.addAppender(app);
        try {
            ProtocolLog.warn(ProtocolLog.FUNCTION_CALLING, "tool_call_parse", "bad json");
            assertEquals(1, app.list.size());
            assertTrue(app.list.get(0).getFormattedMessage().startsWith("[protocol=function_calling] {"));
            JsonNode n = payload(app.list.get(0));
            assertEquals("WARN", n.path("level").asText());
            assertEquals("-", n.path("traceId").asText());
        } finally {
            logger.detachAppender(app);
        }

        ToolDefinition mcp = ToolDefinition.builder().name("t").metadata(Map.of("mcp.server", "market")).build();
        ToolDefinition local = ToolDefinition.builder().name("t").build();
        assertEquals(ProtocolLog.MCP, ProtocolLog.protocolOf(mcp));
        assertEquals(ProtocolLog.TOOL_CALLING, ProtocolLog.protocolOf(local));
    }

    @Test
    void everyLlmCallIsLoggedOnceIncludingPathThatWrapsInTracingClient() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ProtocolLog.LOGGER_NAME);
        ListAppender<ILoggingEvent> app = new ListAppender<>();
        app.start();
        logger.addAppender(app);
        try {
            // 标准实现（文本模拟）：模型层每笔都打；外面再包 TracingLlmClient 不重复打
            AtomicInteger invokes = new AtomicInteger();
            PromptFunctionCallingModel model = new PromptFunctionCallingModel("m") {
                @Override
                protected Completion invoke(Invocation inv) {
                    invokes.incrementAndGet();
                    return new Completion("ok", 1, 1);
                }
            };
            FunctionCallingModel traced = new TracingLlmClient(model, null);
            var req = new FunctionCallingModel.ChatRequest("m",
                    List.of(new FunctionCallingModel.Message("user", "ping")), List.of(), 0.0);
            traced.complete(req);
            assertEquals(1, app.list.size(), "model logs once, tracing wrapper must not duplicate");
            assertEquals("chat.completions", payload(app.list.get(0)).path("op").asText());

            // 历史/自定义实现（非标准）：由 TracingLlmClient 兜底补打，仍是每笔一条
            app.list.clear();
            FunctionCallingModel foreign = r -> new FunctionCallingModel.ChatResponse("hi", List.of(), 1, 1);
            new TracingLlmClient(foreign, null).complete(req);
            assertEquals(1, app.list.size());
            assertEquals("hi", payload(app.list.get(0)).path("response")
                    .path("choices").get(0).path("message").path("content").asText());
        } finally {
            logger.detachAppender(app);
        }
    }
}
