/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.prompt.EvalVerdictPort;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集：key + version + cases；JSONL 一行一例（空行/以 # 开头的行跳过）。 */
public final class EvalDataset {

    public record Case(String id, Map<String, Object> input, List<Assertion> assertions, List<String> tags) {
    }

    public record Dataset(String key, int version, List<Case> cases) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private EvalDataset() {
    }

    public static Dataset loadJsonl(String key, int version, Reader reader) throws IOException {
        return loadJsonl(key, version, reader, null);
    }

    public static Dataset loadJsonl(String key, int version, Reader reader, EvalVerdictPort verdictPort) throws IOException {
        List<Case> cases = new ArrayList<>();
        int lineNo = 0;
        try (BufferedReader br = new BufferedReader(reader)) {
            String line;
            while ((line = br.readLine()) != null) {
                lineNo++;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                try {
                    cases.add(parseCase(MAPPER.readTree(trimmed), verdictPort));
                } catch (RuntimeException | IOException e) {
                    throw new IllegalArgumentException("dataset " + key + " line " + lineNo + ": " + e.getMessage(), e);
                }
            }
        }
        return new Dataset(key, version, List.copyOf(cases));
    }

    public static Dataset loadJsonl(String key, int version, Path file, EvalVerdictPort verdictPort) throws IOException {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return loadJsonl(key, version, r, verdictPort);
        }
    }

    public static Dataset loadJsonlText(String key, int version, String text, EvalVerdictPort verdictPort) throws IOException {
        return loadJsonl(key, version, new StringReader(text), verdictPort);
    }

    public static Case parseCase(JsonNode node, EvalVerdictPort verdictPort) {
        String id = node.path("id").asText("");
        if (id.isBlank()) {
            throw new IllegalArgumentException("case id is required");
        }
        Map<String, Object> input = new LinkedHashMap<>();
        JsonNode in = node.path("input");
        if (in.isObject()) {
            input = MAPPER.convertValue(in, Map.class);
        }
        List<Assertion> assertions = new ArrayList<>();
        for (JsonNode a : node.path("assertions")) {
            assertions.add(parseAssertion(a, verdictPort));
        }
        List<String> tags = new ArrayList<>();
        for (JsonNode t : node.path("tags")) {
            tags.add(t.asText());
        }
        return new Case(id, input, List.copyOf(assertions), List.copyOf(tags));
    }

    private static Assertion parseAssertion(JsonNode n, EvalVerdictPort port) {
        String type = n.path("type").asText("");
        return switch (type) {
            case "contains" -> new EvalAssertions.Contains(n.path("value").asText(), n.path("ignoreCase").asBoolean(true));
            case "notContains" -> new EvalAssertions.NotContains(n.path("value").asText(), n.path("ignoreCase").asBoolean(true));
            case "regex" -> new EvalAssertions.Regex(req(n, "pattern"));
            case "toolCalled" -> new EvalAssertions.ToolCalled(req(n, "tool"));
            case "toolNotCalled" -> new EvalAssertions.ToolNotCalled(req(n, "tool"));
            case "maxSteps" -> new EvalAssertions.MaxSteps(n.path("max").asInt());
            case "maxLatencyMs" -> new EvalAssertions.MaxLatencyMs(n.path("max").asLong());
            case "verdict" -> new EvalAssertions.Verdict(port, n.path("expect").asText(""), n.path("minScore").asInt(0));
            default -> throw new IllegalArgumentException("unknown assertion type: " + type);
        };
    }

    private static String req(JsonNode n, String field) {
        String v = n.path(field).asText("");
        if (v.isBlank()) {
            throw new IllegalArgumentException("assertion missing '" + field + "'");
        }
        return v;
    }
}
