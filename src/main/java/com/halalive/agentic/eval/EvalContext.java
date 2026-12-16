/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import com.halalive.agentic.agent.AgentResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 断言可读的执行结果视图：统一 answer/steps/toolNames，屏蔽各引擎 output key 差异。 */
public record EvalContext(AgentResult result, long elapsedMs, Map<String, Object> input) {

    public String answer() {
        if (result == null) {
            return "";
        }
        if (result.getOutput() != null) {
            Object a = result.getOutput().get("answer");
            if (a == null) {
                a = result.getOutput().get("finalResponse");
            }
            if (a != null) {
                return String.valueOf(a);
            }
        }
        return result.getMessage() == null ? "" : result.getMessage();
    }

    public int steps() {
        return stepsOf(result);
    }

    public static int stepsOf(AgentResult result) {
        if (result == null || result.getOutput() == null) {
            return 0;
        }
        Object v = result.getOutput().get("steps");
        if (v == null) {
            v = result.getOutput().get("iterations");
        }
        return v instanceof Number n ? n.intValue() : 0;
    }

    public List<String> toolNames() {
        if (result == null || result.getToolCalls() == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (AgentResult.ToolCallRecord c : result.getToolCalls()) {
            if (c.getToolName() != null) {
                out.add(c.getToolName());
            }
        }
        return Collections.unmodifiableList(out);
    }
}
