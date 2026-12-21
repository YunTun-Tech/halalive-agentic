/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.orchestration.plan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.protocol.functioncalling.FunctionCallingModel;

import java.util.ArrayList;
import java.util.List;

/**
 * 用模型规划：要求它只输出 JSON；解析失败退回单步计划，不抛异常、不卡住对话。
 *
 * <pre>
 * {"steps":[{"id":"1","description":"查客户所在国进口要求","expected":"HS 编码与认证要求"}]}
 * </pre>
 *
 * <p>兼容 ```json 代码块与前后废话：截第一个 { 到最后一个 }。</p>
 *
 * @author devon
 */
public final class LlmPlanner implements Planner {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM = """
            你是任务规划器。把目标拆成 2-6 个可执行步骤，每步一句话，动词开头。
            只输出 JSON：{"steps":[{"id":"1","description":"...","expected":"..."}]}
            不要解释，不要代码块以外的内容。
            """;

    private final FunctionCallingModel llm;
    private final String model;
    private final int maxSteps;

    public LlmPlanner(FunctionCallingModel llm, String model) {
        this(llm, model, 6);
    }

    public LlmPlanner(FunctionCallingModel llm, String model, int maxSteps) {
        this.llm = llm;
        this.model = model;
        this.maxSteps = maxSteps <= 0 ? 6 : maxSteps;
    }

    @Override
    public Plan plan(String goal, List<String> observations) {
        String user = "目标：" + goal
                + (observations == null || observations.isEmpty()
                ? ""
                : "\n已完成/失败的情况：\n- " + String.join("\n- ", observations));
        FunctionCallingModel.ChatResponse resp = llm.complete(new FunctionCallingModel.ChatRequest(
                model,
                List.of(new FunctionCallingModel.Message("system", SYSTEM),
                        new FunctionCallingModel.Message("user", user)),
                List.of(), 0.1));
        String text = resp == null || resp.content() == null ? "" : resp.content();
        List<PlanStep> steps = parse(text);
        if (steps.isEmpty()) {
            steps = List.of(new PlanStep("1", goal, ""));
        }
        return new Plan(goal, steps.size() > maxSteps ? steps.subList(0, maxSteps) : steps);
    }

    List<PlanStep> parse(String text) {
        String json = extract(text);
        if (json == null) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            List<PlanStep> out = new ArrayList<>();
            int i = 1;
            for (JsonNode n : root.path("steps")) {
                String desc = n.path("description").asText("");
                if (desc.isBlank()) {
                    continue;
                }
                out.add(new PlanStep(n.path("id").asText(String.valueOf(i)), desc,
                        n.path("expected").asText("")));
                i++;
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private String extract(String text) {
        if (text == null) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        return start < 0 || end <= start ? null : text.substring(start, end + 1);
    }
}
