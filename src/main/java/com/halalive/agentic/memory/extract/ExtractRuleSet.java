/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 抽取规则集：默认从 classpath {@code memory/extract-rules.json} 读，可外挂文件覆盖。
 *
 * <p>覆盖方式（优先级从高到低）：</p>
 * <ol>
 *   <li>{@code -Dhalalive.memory.extract-rules=/abs/path/rules.json}</li>
 *   <li>{@code ~/.halalive/memory/extract-rules.json}</li>
 *   <li>classpath 默认规则</li>
 * </ol>
 *
 * <p>生产上还可以由 {@code tb_system_config} 下发同一段 JSON，交给
 * {@link #load(InputStream)} 解析——框架模块本身不连库。</p>
 *
 * @author devon
 */
public final class ExtractRuleSet {

    private static final String DEFAULT_RESOURCE = "/memory/extract-rules.json";
    private static final String PROPERTY = "halalive.memory.extract-rules";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final List<RuleSpec> rules;

    private ExtractRuleSet(List<RuleSpec> rules) {
        this.rules = List.copyOf(rules);
    }

    public static ExtractRuleSet of(List<RuleSpec> rules) {
        rules.forEach(RuleSpec::validate);
        return new ExtractRuleSet(rules);
    }

    /** 默认规则：先看系统属性，再看用户目录，最后回落 classpath。 */
    public static ExtractRuleSet defaults() {
        String external = System.getProperty(PROPERTY);
        if (external != null && !external.isBlank()) {
            return load(Path.of(external));
        }
        Path userFile = Path.of(System.getProperty("user.home"), ".halalive", "memory", "extract-rules.json");
        if (Files.isRegularFile(userFile)) {
            return load(userFile);
        }
        try (InputStream in = ExtractRuleSet.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource: " + DEFAULT_RESOURCE);
            }
            return load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static ExtractRuleSet load(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("read extract rules failed: " + file, e);
        }
    }

    public static ExtractRuleSet load(InputStream in) {
        try {
            Root root = MAPPER.readValue(in, Root.class);
            if (root == null || root.rules == null || root.rules.isEmpty()) {
                throw new IllegalArgumentException("extract rules is empty");
            }
            return of(new ArrayList<>(root.rules));
        } catch (IOException e) {
            throw new UncheckedIOException("parse extract rules failed", e);
        }
    }

    public List<RuleSpec> rules() {
        return rules;
    }

    /** JSON 根对象。 */
    public static final class Root {
        public List<RuleSpec> rules;
    }
}
