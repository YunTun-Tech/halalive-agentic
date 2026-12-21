/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.functioncalling;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.capability.ToolDefinition;
import com.halalive.agentic.protocol.ProtocolLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 标准协议①的文本模拟编解码：把工具 schema 渲染进 prompt，解析模型输出的 ```tool_call 块。
 *
 * <p>供应商没有原生 {@code tools} 参数时（halalive-text）统一走这里，不再每个宿主模块复制一份。
 * 解析策略：</p>
 * <ol>
 *   <li>宽松 ObjectMapper（单引号/裸字段名/尾逗号/注释/缺值都收）；</li>
 *   <li>括号配对提取（字符串内的括号/转义换行不算），兜底 ```json 围栏与裸 JSON；</li>
 *   <li>解析失败先做一遍轻量 JSON 修复（{@link ToolCallJsonRepair}），再解析；</li>
 *   <li>还是失败 → 由调用方（{@link PromptFunctionCallingModel}）给模型一次纠正重试。</li>
 * </ol>
 *
 * @author devon
 */
public final class ToolCallTextCodec {

    private static final Logger log = LoggerFactory.getLogger(ToolCallTextCodec.class);

    private static final ObjectMapper M = new ObjectMapper()
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_UNQUOTED_CONTROL_CHARS, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_SINGLE_QUOTES, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_UNQUOTED_FIELD_NAMES, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_MISSING_VALUES, true)
            .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER, true)
            .configure(com.fasterxml.jackson.core.json.JsonReadFeature.ALLOW_TRAILING_COMMA.mappedFeature(), true);

    private ToolCallTextCodec() {
    }

    /** 把工具 schema 渲染进 prompt（渲染文本为 Markdown 清单，schema 优先用 JSON Schema 字段）。 */
    public static String renderTools(List<ToolDefinition> tools) {
        if (tools == null || tools.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n## Available Tools\n");
        sb.append("To call a tool, reply ONLY with:\n```tool_call\n")
                .append("{\"tool\": \"<name>\", \"arguments\": {...}}\n```\n");
        for (ToolDefinition d : tools) {
            sb.append("- ").append(d.getName()).append(": ").append(d.getDescription()).append('\n');
            if (d.getParameters() != null && !d.getParameters().isEmpty()) {
                for (ToolDefinition.ParameterDef p : d.getParameters()) {
                    sb.append("  - ").append(p.getName()).append(" (").append(p.getType()).append(')')
                            .append(p.isRequired() ? " [required]" : " [optional]")
                            .append(": ").append(p.getDescription()).append('\n');
                }
            } else if (d.getInputSchemaJson() != null && !d.getInputSchemaJson().isBlank()) {
                sb.append("  - arguments (inputSchema): ").append(d.getInputSchemaJson()).append('\n');
            }
        }
        return sb.toString();
    }

    /** 模型这一轮明显想调工具（出现 tool_call 围栏或 tool/arguments 键），只是 JSON 没解析出来。 */
    public static boolean looksLikeToolCallAttempt(String content) {
        if (content == null || content.isBlank()) return false;
        if (content.contains("```tool_call")) return true;
        return (content.contains("\"tool\"") || content.contains("\"arguments\""))
                && content.contains("{") && content.contains("}");
    }

    /** 解析工具调用块；解析失败的原始块交给 sink（可为 null），并由默认 logger 告警。 */
    public static List<FunctionCallingModel.ToolCall> parseToolCalls(String content, Consumer<String> unparsableSink) {
        List<FunctionCallingModel.ToolCall> out = new ArrayList<>();
        if (content == null || content.isEmpty()) return out;
        for (String block : extractToolCallBlocks(content)) {
            Map<String, Object> node = parseLenient(block);
            if (node == null) {
                ProtocolLog.warn(ProtocolLog.FUNCTION_CALLING, "tool_call_parse",
                        "unparsable tool_call block (len=" + block.length() + " chars): " + block);
                if (unparsableSink != null) {
                    unparsableSink.accept(block);
                }
                continue;
            }
            Object name = node.get("tool") != null ? node.get("tool") : node.get("name");
            if (name == null) continue;
            Object args = node.get("arguments") != null ? node.get("arguments") : node.get("args");
            Map<String, Object> argMap = Map.of();
            if (args instanceof Map<?, ?> am) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cast = (Map<String, Object>) am;
                argMap = cast;
            } else if (args instanceof String as && !as.isBlank()) {
                // 模型偶尔把 arguments 输出成 JSON 字符串：再解析一次，别把字符串当参数表
                Map<String, Object> nested = parseLenient(as);
                if (nested != null) {
                    argMap = nested;
                }
            }
            out.add(new FunctionCallingModel.ToolCall("call_" + UUID.randomUUID().toString().substring(0, 8),
                    String.valueOf(name), argMap));
        }
        return out;
    }

    /** 解析工具调用块；解析失败的只记日志（不落盘，落盘由 {@link PromptFunctionCallingModel} 负责）。 */
    public static List<FunctionCallingModel.ToolCall> parseToolCalls(String content) {
        return parseToolCalls(content, null);
    }

    /** 标准解析 → 失败则轻量修复（补逗号/冒号/转义换行）后再解析 → 再失败返回 null。 */
    @SuppressWarnings("unchecked")
    static Map<String, Object> parseLenient(String json) {
        if (json == null || json.isBlank()) return null;
        String text = json.trim();
        try {
            Object v = M.readValue(text, Map.class);
            return v instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
        } catch (Exception first) {
            try {
                String repaired = ToolCallJsonRepair.repair(text);
                Object v = M.readValue(repaired, Map.class);
                return v instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
            } catch (Exception second) {
                log.debug("[LLM-ADAPTER] tool_call repair failed: first={} repaired={}",
                        first.getMessage(), second.getMessage());
                return null;
            }
        }
    }

    /**
     * 按平衡大括号切出 ```tool_call 块里的 JSON（字符串内的括号/转义换行不算），不再用非贪婪正则——
     * 正则遇到字符串里的 } 或裸换行会切错/解析失败。兜底再认 ```json 围栏与裸 JSON。
     */
    public static List<String> extractToolCallBlocks(String content) {
        List<String> blocks = new ArrayList<>();
        scanFences(content, "```tool_call", blocks);
        if (blocks.isEmpty()) {
            scanFences(content, "```json", blocks);
        }
        if (blocks.isEmpty()) {
            scanFences(content, "```", blocks);
        }
        if (blocks.isEmpty()) {
            String t = content.trim();
            int start = t.indexOf('{');
            if (start >= 0 && (t.contains("\"tool\"") || t.contains("\"arguments\""))) {
                int end = findObjectEnd(t, start);
                blocks.add(end > start ? t.substring(start, end + 1) : t.substring(start));
            }
        }
        return blocks;
    }

    private static void scanFences(String content, String marker, List<String> blocks) {
        int from = 0;
        while (true) {
            int i = content.indexOf(marker, from);
            if (i < 0) break;
            int j = i + marker.length();
            while (j < content.length() && Character.isWhitespace(content.charAt(j))) j++;
            if (j >= content.length() || content.charAt(j) != '{') {
                from = Math.max(j, i + marker.length());
                continue;
            }
            int end = findObjectEnd(content, j);
            String block = end < 0 ? content.substring(j) : content.substring(j, end + 1);
            // ```json / ``` 围栏也先收下，parse 阶段再按是否含 tool/name 丢弃，避免误丢合法 tool_call。
            blocks.add(block);
            if (end < 0) break;
            from = end + 1;
        }
    }

    private static int findObjectEnd(String s, int start) {
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }
}
