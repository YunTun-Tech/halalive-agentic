package com.halalive.agentic.orchestration.react;

import com.halalive.agentic.capability.ToolDefinition;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OpenAI 兼容客户端：请求体（工具 schema / 回调消息）与响应解析、重试。
 */
class OpenAiLlmClientTest {

    @Test
    void sendsToolSchemaAndParsesToolCalls() throws IOException {
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = stub(200, """
                {"choices":[{"message":{"content":"","tool_calls":[
                  {"id":"call_1","type":"function",
                   "function":{"name":"order_status","arguments":"{\\"orderNo\\":\\"A1\\"}"}}]},
                  "finish_reason":"tool_calls"}],
                 "usage":{"prompt_tokens":12,"completion_tokens":5}}
                """, bodies);
        try {
            OpenAiLlmClient client = new OpenAiLlmClient(url(server), "k", "qwen", Duration.ofSeconds(3), 0);
            LlmClient.ChatResponse resp = client.complete(new LlmClient.ChatRequest(
                    "qwen",
                    List.of(new LlmClient.Message("system", "你是客服"),
                            new LlmClient.Message("user", "A1 到哪了")),
                    List.of(orderTool()), 0.1));

            assertEquals(1, resp.toolCalls().size());
            assertEquals("order_status", resp.toolCalls().get(0).name());
            assertEquals("A1", resp.toolCalls().get(0).arguments().get("orderNo"));
            assertEquals(12, resp.promptTokens());
            assertEquals(5, resp.completionTokens());

            String body = bodies.get(0);
            assertTrue(body.contains("\"tool_choice\":\"auto\""));
            assertTrue(body.contains("\"name\":\"order_status\""));
            assertTrue(body.contains("\"required\":[\"orderNo\"]"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void secondRoundCarriesAssistantToolCallsAndToolCallId() throws IOException {
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = stub(200, """
                {"choices":[{"message":{"content":"已发货"}}],"usage":{"prompt_tokens":20,"completion_tokens":8}}
                """, bodies);
        try {
            OpenAiLlmClient client = new OpenAiLlmClient(url(server), null, "qwen", Duration.ofSeconds(3), 0);
            LlmClient.ToolCall call = new LlmClient.ToolCall("call_1", "order_status", Map.of("orderNo", "A1"));

            client.complete(new LlmClient.ChatRequest("qwen", List.of(
                    new LlmClient.Message("user", "A1 到哪了"),
                    new LlmClient.Message("assistant", "", null, List.of(call)),
                    new LlmClient.Message("tool", "已发货", "call_1", List.of())), List.of(), 0.1));

            String body = bodies.get(0);
            assertTrue(body.contains("\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\""));
            assertTrue(body.contains("\"arguments\":\"{\\\"orderNo\\\":\\\"A1\\\"}\""), "arguments 必须是 JSON 字符串");
            assertTrue(body.contains("\"tool_call_id\":\"call_1\""));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void retriesOnServerErrorThenSucceeds() throws IOException {
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int n = hits.incrementAndGet();
            String body = n == 1 ? "{\"error\":\"boom\"}"
                    : "{\"choices\":[{\"message\":{\"content\":\"ok\"}}],\"usage\":{}}";
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(n == 1 ? 500 : 200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            OpenAiLlmClient client = new OpenAiLlmClient(url(server), null, "m", Duration.ofSeconds(3), 1);
            LlmClient.ChatResponse resp = client.complete(new LlmClient.ChatRequest(
                    "m", List.of(new LlmClient.Message("user", "hi")), List.of(), 0.0));

            assertEquals("ok", resp.content());
            assertEquals(2, hits.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void clientErrorIsNotRetriedAndSurfacesMessage() throws IOException {
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            byte[] out = "{\"error\":\"bad tool schema\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            OpenAiLlmClient client = new OpenAiLlmClient(url(server), null, "m", Duration.ofSeconds(3), 3);
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> client.complete(new LlmClient.ChatRequest(
                            "m", List.of(new LlmClient.Message("user", "hi")), List.of(), 0.0)));
            assertTrue(e.getMessage().contains("400"));
            assertEquals(1, hits.get(), "4xx 不重试");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void resolvesEndpointsForCommonProviders() {
        assertEquals("https://api.openai.com/v1/chat/completions",
                OpenAiLlmClient.resolveEndpoint("https://api.openai.com"));
        assertEquals("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
                OpenAiLlmClient.resolveEndpoint("https://dashscope.aliyuncs.com/compatible-mode/v1"));
        assertEquals("http://localhost:11434/v1/chat/completions",
                OpenAiLlmClient.resolveEndpoint("http://localhost:11434"));
        assertEquals("https://x.openai.azure.com/openai/deployments/d1/chat/completions?api-version=2024-10-21",
                OpenAiLlmClient.resolveEndpoint(
                        "https://x.openai.azure.com/openai/deployments/d1/chat/completions?api-version=2024-10-21"));
    }


    @Test
    void streamsSseChunksAndReassemblesToolCalls() throws IOException {
        List<String> deltas = new java.util.concurrent.CopyOnWriteArrayList<>();
        String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"好\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\","
                + "\"function\":{\"name\":\"order_status\",\"arguments\":\"{\\\"orderNo\\\":\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,"
                + "\"function\":{\"arguments\":\"\\\"A1\\\"}\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{}}],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4}}\n\n"
                + "data: [DONE]\n\n";

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] out = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        try {
            OpenAiLlmClient client = new OpenAiLlmClient(url(server), null, "qwen", Duration.ofSeconds(3), 0);
            LlmClient.ChatResponse resp = client.completeStream(
                    new LlmClient.ChatRequest("qwen",
                            List.of(new LlmClient.Message("user", "hi")), List.of(), 0.0),
                    new LlmClient.StreamListener() {
                        @Override
                        public void onDelta(String token) {
                            deltas.add(token);
                        }
                    });

            assertEquals(List.of("你", "好"), deltas);
            assertEquals("你好", resp.content());
            assertEquals(1, resp.toolCalls().size());
            assertEquals("order_status", resp.toolCalls().get(0).name());
            assertEquals("A1", resp.toolCalls().get(0).arguments().get("orderNo"));
            assertEquals(9, resp.promptTokens());
            assertEquals(4, resp.completionTokens());
        } finally {
            server.stop(0);
        }
    }

    private ToolDefinition orderTool() {
        return ToolDefinition.builder()
                .name("order_status")
                .description("查订单状态")
                .parameters(List.of(
                        ToolDefinition.ParameterDef.builder()
                                .name("orderNo").type("string").description("订单号").required(true).build()))
                .build();
    }

    private String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private HttpServer stub(int status, String body, List<String> bodies) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        return server;
    }
}
