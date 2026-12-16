package com.halalive.agentic.orchestration.react;

import com.halalive.agentic.agent.Agent;
import com.halalive.agentic.agent.AgentBuilder;
import com.halalive.agentic.agent.AgentContext;
import com.halalive.agentic.capability.DefaultToolRegistry;
import com.halalive.agentic.capability.Tool;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.capability.ToolInput;
import com.halalive.agentic.capability.ToolResult;
import com.halalive.agentic.context.ContextBudget;
import com.halalive.agentic.orchestration.AgentEngine;
import com.halalive.agentic.orchestration.llm.LlmClient;
import com.halalive.agentic.trace.SpanRecorder;
import com.halalive.agentic.trace.TraceRecorder;
import com.halalive.agentic.trace.TraceSampler;
import com.halalive.agentic.trace.TraceSpan;
import com.halalive.agentic.trace.TracingEngine;
import com.halalive.agentic.trace.TracingLlmClient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReActTracingTest {

    private Tool echoTool() {
        ToolDefinition def = ToolDefinition.builder().name("echo").description("echo tool").build();
        return new Tool() {
            @Override
            public ToolDefinition getDefinition() {
                return def;
            }

            @Override
            public CompletableFuture<ToolResult> execute(ToolInput input) {
                return CompletableFuture.completedFuture(ToolResult.builder()
                        .invocationId(input.getInvocationId()).success(true).data("ok").build());
            }
        };
    }

    @Test
    void reactRunEmitsStepLlmAndToolSpans() {
        AtomicInteger calls = new AtomicInteger();
        LlmClient scripted = req -> {
            if (calls.getAndIncrement() == 0) {
                return new LlmClient.ChatResponse("", List.of(
                        new LlmClient.ToolCall("c1", "echo", Map.of("x", 1))), 10, 2);
            }
            return new LlmClient.ChatResponse("done", List.of(), 20, 3);
        };

        DefaultToolRegistry registry = new DefaultToolRegistry();
        registry.register(echoTool());

        ReActEngine react = new ReActEngine(new TracingLlmClient(scripted), null, 4, 0.1, 5000, null,
                ContextBudget.defaults());
        List<TraceSpan> spans = new ArrayList<>();
        TracingEngine engine = new TracingEngine((AgentEngine) react, TraceRecorder.noop(),
                "t-agent", "REACT", spans::add, TraceSampler.always(), null);

        Agent agent = AgentBuilder.builder().model("m").instructions("i").build();
        engine.execute(agent, AgentContext.builder()
                .input(Map.of("text", "hi"))
                .toolRegistry(registry)
                .build()).join();

        TraceSpan root = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.RUN).findFirst().orElse(null);
        assertNotNull(root);
        TraceSpan step = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.STEP).findFirst().orElse(null);
        assertNotNull(step, "必须有 STEP span");
        assertEquals(root.spanId(), step.parentSpanId(), "STEP 的 parent 是 RUN");

        TraceSpan tool = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.TOOL).findFirst().orElse(null);
        assertNotNull(tool, "必须有 TOOL span");
        assertEquals("tool.echo", tool.name());
        assertEquals(step.spanId(), tool.parentSpanId(), "TOOL 的 parent 是当前 STEP");
        assertTrue(String.valueOf(tool.attributes().get("tool.args_summary")).contains("x"));

        TraceSpan llm = spans.stream().filter(s -> s.kind() == TraceSpan.Kind.LLM).findFirst().orElse(null);
        assertNotNull(llm, "必须有 LLM span");
        assertEquals(step.spanId(), llm.parentSpanId(), "LLM 的 parent 是当前 STEP");
    }
}
