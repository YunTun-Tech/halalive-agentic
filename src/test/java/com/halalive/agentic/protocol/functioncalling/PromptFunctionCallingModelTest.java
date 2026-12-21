package com.halalive.agentic.protocol.functioncalling;

import com.halalive.agentic.capability.ToolDefinition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标准协议①：文本模拟适配骨架 —— 渲染 → 解析 → 纠错重试。
 */
class PromptFunctionCallingModelTest {

    private static ToolDefinition tool() {
        return ToolDefinition.builder()
                .name("search_knowledge")
                .description("查知识库")
                .inputSchemaJson("{\"type\":\"object\",\"properties\":{\"q\":{\"type\":\"string\"}}}")
                .build();
    }

    @Test
    void parsesToolCallFenceAndReportsPromptEmulated() {
        List<PromptFunctionCallingModel.Invocation> seen = new ArrayList<>();
        PromptFunctionCallingModel model = new PromptFunctionCallingModel("deepseek-v4-flash") {
            @Override
            protected Completion invoke(Invocation inv) {
                seen.add(inv);
                return new Completion("```tool_call\n{\"tool\":\"search_knowledge\",\"arguments\":{\"q\":\"HACCP\"}}\n```", 10, 5);
            }
        };
        var req = new FunctionCallingModel.ChatRequest("default",
                List.of(new FunctionCallingModel.Message("user", "查 HACCP")), List.of(tool()), 0.0);
        var resp = model.complete(req);
        assertEquals(ToolCallingMode.PROMPT_EMULATED, model.callingMode());
        assertEquals("deepseek-v4-flash", seen.get(0).model());
        assertTrue(seen.get(0).userInput().contains("search_knowledge"));
        assertEquals(1, resp.toolCalls().size());
        assertEquals("search_knowledge", resp.toolCalls().get(0).name());
        assertEquals("HACCP", resp.toolCalls().get(0).arguments().get("q"));
    }

    @Test
    void repairsMalformedJsonThenSucceeds() {
        PromptFunctionCallingModel model = new PromptFunctionCallingModel("m") {
            @Override
            protected Completion invoke(Invocation inv) {
                return new Completion("```tool_call\n{'tool':'search_knowledge','arguments':{'q':'salt' 'lang':'en'}}\n```", 1, 1);
            }
        };
        var resp = model.complete(new FunctionCallingModel.ChatRequest("m",
                List.of(new FunctionCallingModel.Message("user", "salt")), List.of(tool()), 0.0));
        assertEquals(1, resp.toolCalls().size());
        assertEquals("salt", resp.toolCalls().get(0).arguments().get("q"));
        assertEquals("en", resp.toolCalls().get(0).arguments().get("lang"));
    }

    @Test
    void retriesOnceWithHigherBudgetWhenBlockUnparsable() {
        AtomicInteger calls = new AtomicInteger();
        List<Integer> budgets = new ArrayList<>();
        PromptFunctionCallingModel model = new PromptFunctionCallingModel("m", 4096, 16384) {
            @Override
            protected Completion invoke(Invocation inv) {
                budgets.add(inv.maxTokens());
                return calls.incrementAndGet() == 1
                        ? new Completion("```tool_call\n{\"tool\":\"search_knowledge\",\"arguments\":{\"q\":\"trun", 3, 2)
                        : new Completion("```tool_call\n{\"tool\":\"search_knowledge\",\"arguments\":{\"q\":\"ok\"}}\n```", 4, 3);
            }
        };
        var resp = model.complete(new FunctionCallingModel.ChatRequest("m",
                List.of(new FunctionCallingModel.Message("user", "x")), List.of(tool()), 0.0));
        assertEquals(2, calls.get());
        assertEquals(List.of(4096, 16384), budgets);
        assertEquals(1, resp.toolCalls().size());
        assertEquals("ok", resp.toolCalls().get(0).arguments().get("q"));
        assertEquals(7, resp.promptTokens());
        assertEquals(5, resp.completionTokens());
    }

    @Test
    void noToolsMeansNoToolsBlockAndProviderDefaultBudget() {
        List<PromptFunctionCallingModel.Invocation> seen = new ArrayList<>();
        PromptFunctionCallingModel model = new PromptFunctionCallingModel("m") {
            @Override
            protected Completion invoke(Invocation inv) {
                seen.add(inv);
                return new Completion("plain answer", 1, 1);
            }
        };
        var resp = model.complete(new FunctionCallingModel.ChatRequest("m",
                List.of(new FunctionCallingModel.Message("user", "hi")), List.of(), 0.0));
        assertFalse(seen.get(0).withTools());
        assertEquals(0, seen.get(0).maxTokens());
        assertFalse(seen.get(0).userInput().contains("Available Tools"));
        assertTrue(resp.toolCalls().isEmpty());
        assertEquals("plain answer", resp.content());
    }
}
