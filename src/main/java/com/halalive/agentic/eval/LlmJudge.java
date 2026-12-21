/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

import java.util.List;

/** LLM-as-judge：确定性 temperature=0、只认首个 JSON 对象、解析失败 fail-closed（0 分不通过）。 */
public final class LlmJudge {

    public record Verdict(int score, boolean pass, String rationale) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public Verdict judge(FunctionCallingModel judgeClient, String rubric, String input, String output) {
        if (judgeClient == null || rubric == null || rubric.isBlank()) {
            return new Verdict(0, false, "judge not configured");
        }
        String prompt = rubric
                + "\n\n【输入】\n" + nullToEmpty(input)
                + "\n\n【输出】\n" + nullToEmpty(output)
                + "\n\n只返回一个 JSON 对象，不要额外解释：{\"score\":0-5,\"pass\":true|false,\"rationale\":\"简短依据\"}";
        try {
            FunctionCallingModel.ChatResponse resp = judgeClient.complete(new FunctionCallingModel.ChatRequest(
                    "judge", List.of(new FunctionCallingModel.Message("user", prompt)), List.of(), 0.0));
            JsonNode node = firstObject(resp == null ? null : resp.content());
            if (node == null) {
                return new Verdict(0, false, "judge output not json");
            }
            int score = Math.max(0, Math.min(5, node.path("score").asInt(0)));
            boolean pass = node.has("pass") ? node.path("pass").asBoolean() : score >= 4;
            return new Verdict(score, pass, node.path("rationale").asText(""));
        } catch (RuntimeException e) {
            return new Verdict(0, false, "judge error: " + e.getClass().getSimpleName());
        }
    }

    private static JsonNode firstObject(String text) {
        if (text == null) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return MAPPER.readTree(text.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
