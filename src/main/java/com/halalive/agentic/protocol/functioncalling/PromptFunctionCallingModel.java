/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.functioncalling;

import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.observe.AgentPromptLog;
import com.halalive.agentic.protocol.ProtocolLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 标准协议①的「文本模拟」适配骨架：供应商只给纯文本补全（halalive-text 等），
 * 把 {@link #invoke(Invocation)} 接到自己的模型服务上即可，render → 解析 → 纠错重试 → 失败落盘
 * 由基类统一负责。
 *
 * <p>新供应商的绑定只需：</p>
 * <pre>
 * public class TextFunctionCallingModel extends PromptFunctionCallingModel {
 *     protected Completion invoke(Invocation inv) {
 *         var resp = factory.getService(inv.model()).generate(buildRequest(inv));
 *         return new Completion(resp.getContent(), resp.getInputTokens(), resp.getOutputTokens());
 *     }
 * }
 * </pre>
 *
 * <p>{@link Invocation#maxTokens()} 为 0 表示沿用供应商标配；工具调用轮次与纠错重试按构造时配置抬高上限。
 * 工具调用解析失败的完整原文追加落盘到 {@link #failureDumpDir()} 下的 {@code llm-toolcall-fail.log}。</p>
 *
 * @author devon
 */
public abstract class PromptFunctionCallingModel implements FunctionCallingModel {

    private static final Logger log = LoggerFactory.getLogger(PromptFunctionCallingModel.class);

    /** 工具调用轮次默认输出上限（模型注册表默认 8192，长 messages/长 arguments 容易被截断成半截 JSON）。 */
    public static final int DEFAULT_TOOL_CALL_MAX_TOKENS = 16384;

    /** 纠错重试默认输出上限（要给足以容纳完整 tool_call JSON）。 */
    public static final int DEFAULT_RETRY_MAX_TOKENS = 16384;

    private static final String CORRECTION_SUFFIX = "\n\n## CORRECTION\n"
            + "Your previous reply contained a tool_call block that is NOT valid JSON (malformed or truncated).\n"
            + "Reply again with ONLY ONE ```tool_call code fence containing a single valid JSON object:\n"
            + "{\"tool\": \"<tool_name>\", \"arguments\": {...}}\n"
            + "Rules: double quotes for every key/string, escape newlines inside strings as \\n, "
            + "never nest a JSON string inside another string (arguments must be a real JSON object), "
            + "no prose before or after the fence.\n";

    private final String defaultModel;
    private final int toolCallMaxTokens;
    private final int retryMaxTokens;

    protected PromptFunctionCallingModel(String defaultModel) {
        this(defaultModel, DEFAULT_TOOL_CALL_MAX_TOKENS, DEFAULT_RETRY_MAX_TOKENS);
    }

    protected PromptFunctionCallingModel(String defaultModel, int toolCallMaxTokens, int retryMaxTokens) {
        this.defaultModel = defaultModel;
        this.toolCallMaxTokens = toolCallMaxTokens <= 0 ? DEFAULT_TOOL_CALL_MAX_TOKENS : toolCallMaxTokens;
        this.retryMaxTokens = retryMaxTokens <= 0 ? DEFAULT_RETRY_MAX_TOKENS : retryMaxTokens;
    }

    /** 一次纯文本补全的入参。maxTokens=0 表示沿用供应商标配。 */
    public record Invocation(String model, String systemPrompt, String userInput,
                             int maxTokens, boolean withTools) {
    }

    /** 一次纯文本补全的结果。 */
    public record Completion(String content, int promptTokens, int completionTokens) {
    }

    /** 供应商绑定钩子：拿 system + user 文本调自己的模型服务，失败可直接抛异常。 */
    protected abstract Completion invoke(Invocation invocation);

    public String defaultModel() {
        return defaultModel;
    }

    @Override
    public ToolCallingMode callingMode() {
        return ToolCallingMode.PROMPT_EMULATED;
    }

    /** 请求模型为 "default"（蓝图未指定）或空时映射到默认模型，trace/明细/计费统一用真实模型名。 */
    @Override
    public String resolveModel(String requested) {
        if (requested == null || requested.isBlank() || "default".equals(requested)) {
            return defaultModel;
        }
        return requested;
    }

    @Override
    public ChatResponse complete(ChatRequest req) {
        long t0 = System.currentTimeMillis();
        String model = resolveModel(req.model());
        AgentPromptLog.logResolvedModel(
                AgentPromptLog.currentAgentType(), req.model(), model, defaultModel);
        try {
            ChatResponse resp = completeOnce(req, model);
            ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "prompt_emulated", req, resp, model,
                    System.currentTimeMillis() - t0, null);
            return resp;
        } catch (RuntimeException e) {
            ProtocolLog.llm(ProtocolLog.FUNCTION_CALLING, "prompt_emulated", req, null, model,
                    System.currentTimeMillis() - t0, e);
            throw e;
        }
    }

    private ChatResponse completeOnce(ChatRequest req, String model) {
        StringBuilder sys = new StringBuilder();
        StringBuilder user = new StringBuilder();
        for (Message m : req.messages() == null ? List.<Message>of() : req.messages()) {
            switch (m.role() == null ? "user" : m.role()) {
                case "system" -> sys.append(m.content() == null ? "" : m.content()).append('\n');
                case "assistant" -> user.append("\n[assistant] ")
                        .append(m.content() == null ? "" : m.content()).append('\n');
                case "tool" -> user.append("\n[observation ").append(m.toolCallId()).append("] ")
                        .append(m.content() == null ? "" : m.content()).append('\n');
                default -> user.append(m.content() == null ? "" : m.content()).append('\n');
            }
        }
        String toolsBlock = renderTools(req.tools());
        String input = toolsBlock + "\n" + user;
        String system = sys.length() == 0 ? null : sys.toString();

        boolean hasTools = req.tools() != null && !req.tools().isEmpty();
        Completion first = invoke(new Invocation(model, system, input,
                hasTools ? toolCallMaxTokens : 0, hasTools));
        if (first == null) {
            throw new IllegalStateException("LLM call failed (model=" + model + "): text layer returned null");
        }
        String content = first.content() == null ? "" : first.content();
        int in = first.promptTokens();
        int out = first.completionTokens();
        List<ToolCall> calls = new ArrayList<>(ToolCallTextCodec.parseToolCalls(content, this::dumpRawToolCallFailure));

        // 纠错重试：输出里明显有 tool_call 块却解析不出任何调用（JSON 非法/被截断）→ 让模型只重发合法 JSON
        if (calls.isEmpty() && hasTools && ToolCallTextCodec.looksLikeToolCallAttempt(content)) {
            ProtocolLog.warn(ProtocolLog.FUNCTION_CALLING, "corrective_retry",
                    "tool_call block present but unparsable; corrective retry once (contentChars=" + content.length() + ")");
            Completion retry = invoke(new Invocation(model, system, input + CORRECTION_SUFFIX,
                    retryMaxTokens, true));
            if (retry != null && retry.content() != null) {
                in += retry.promptTokens();
                out += retry.completionTokens();
                content = retry.content();
                calls = new ArrayList<>(ToolCallTextCodec.parseToolCalls(content, this::dumpRawToolCallFailure));
            }
        }
        return new ChatResponse(content, calls, in, out);
    }

    protected String renderTools(List<ToolDefinition> tools) {
        return ToolCallTextCodec.renderTools(tools);
    }

    /** 解析失败的完整原文落盘（追加），便于复现；目录可用 -Dagentic.llm.toolcall-fail-dir 指定。 */
    protected void dumpRawToolCallFailure(String raw) {
        try {
            // 与 logback 同一个目录（logging.file.path，application*.yml 配 ./log）；
            // logging.file.path 是 Spring 配置、不在 JVM system property 里，回退默认必须写 log 而不是 logs，
            // 否则会在同级再建一个 logs/ 目录。
            String dir = System.getProperty("agentic.llm.toolcall-fail-dir",
                    System.getProperty("logging.file.path", failureDumpDir()));
            Path d = Paths.get(dir);
            Files.createDirectories(d);
            Path f = d.resolve("llm-toolcall-fail.log");
            String rec = "===== " + LocalDateTime.now() + " (" + raw.length() + " chars) =====\n" + raw + "\n\n";
            Files.write(f, rec.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            log.debug("[LLM-ADAPTER] dump raw tool_call failed: {}", e.toString());
        }
    }

    /** 失败原文落盘目录（未配系统属性时）。 */
    protected String failureDumpDir() {
        return "log";
    }
}
