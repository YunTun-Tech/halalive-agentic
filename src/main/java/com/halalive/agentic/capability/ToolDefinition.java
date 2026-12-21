/*
 * MIT License
 *
 * Copyright (c) 2026 halalive.com
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */


package com.halalive.agentic.capability;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Declarative tool specification — pure description, no execution logic.
 * Inspired by Anthropic's JSON Schema tool declarations.
 */
@Data
@Builder
public class ToolDefinition {
    /** Unique tool identifier (English, snake_case), e.g. "search_ingredient_knowledge" */
    private String name;
    /** English description for AI prompt context */
    private String description;
    /** Chinese display name for admin UI */
    private String displayName;
    /** Chinese display description for admin UI */
    private String displayDescription;
    /** 标准：输入 JSON Schema（OpenAI tools / Anthropic / MCP 同一格式）。新工具一律写这里。 */
    private String inputSchemaJson;

    /**
     * @deprecated 标准 schema 字段是 {@link #inputSchemaJson}（JSON Schema）；本字段是历史重复表达，
     *             仅兼容存量工具定义，新工具不要再写。{@code OpenAiLlmClient} / {@code ToolCallTextCodec}
     *             仍会在 {@code inputSchemaJson} 为空时回退读它。
     */
    @Deprecated
    private List<ParameterDef> parameters;

    private Set<String> tags;
    private boolean requiresApproval;
    private Map<String, Object> metadata;

    /**
     * @deprecated 用 {@link #inputSchemaJson}（JSON Schema）；保留不删，兼容存量工具。
     */
    @Deprecated
    @Data
    @Builder
    public static class ParameterDef {
        private String name;
        private String type;
        private String description;
        private boolean required;
        private Object defaultValue;
    }
}
