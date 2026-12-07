/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.extract;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 一条抽取规则（配置驱动，不写死在代码里）。
 *
 * <p>字段对应 {@code memory/extract-rules.json} 里的一个对象：</p>
 * <pre>
 * {
 *   "id": "diet-pork",
 *   "key": "rule_dietary_pork",
 *   "meaning": "RULE",
 *   "source": "EXPLICIT",
 *   "confidenceK": 1000,
 *   "patterns": ["不吃猪肉", "no\\s*pork"],
 *   "value": "不吃猪肉（含猪油、明胶的也不要）"
 * }
 * </pre>
 *
 * <p>{@code value} 支持占位符：{@code {0}} = 整段匹配，{@code {1}}/{@code {2}} = 第 n 个捕获组。
 * 有捕获组的规则（总部、月采购量）靠占位符取数，无需在代码里拼字符串。</p>
 *
 * <p>业务词表会变（新增禁忌、新渠道、新语言），所以规则必须可改配置而不改代码。</p>
 *
 * @author devon
 */
public final class RuleSpec {

    private String id;
    private String key;
    private String meaning;
    private String source;
    private int confidenceK = 800;
    private List<String> patterns = new ArrayList<>();
    private String value = "";

    public RuleSpec() {
    }

    public RuleSpec(String id, String key, String meaning, String source,
                    int confidenceK, List<String> patterns, String value) {
        this.id = id;
        this.key = key;
        this.meaning = meaning;
        this.source = source;
        this.confidenceK = confidenceK;
        this.patterns = patterns;
        this.value = value;
    }

    public String id() {
        return id;
    }

    public String key() {
        return key;
    }

    public MemorySemanticType meaningType() {
        return MemorySemanticType.valueOf(meaning);
    }

    public MemorySourceType sourceType() {
        return MemorySourceType.valueOf(source);
    }

    public int confidenceK() {
        return confidenceK;
    }

    public List<Pattern> compiled() {
        List<Pattern> out = new ArrayList<>(patterns.size());
        for (String p : patterns) {
            out.add(Pattern.compile(p, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
        }
        return out;
    }

    public String template() {
        return value;
    }

    /** 加载期校验：key 格式、枚举合法、正则可编译。 */
    public void validate() {
        if (key == null || !key.matches("[a-z][a-z0-9_]{2,40}")) {
            throw new IllegalArgumentException("bad rule key: " + id + "/" + key);
        }
        if (patterns == null || patterns.isEmpty()) {
            throw new IllegalArgumentException("rule has no patterns: " + id);
        }
        meaningType();
        sourceType();
        if (confidenceK < 0 || confidenceK > 1000) {
            throw new IllegalArgumentException("bad confidenceK: " + id);
        }
        compiled();   // 抛 PatternSyntaxException 即为配置错误
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getMeaning() {
        return meaning;
    }

    public void setMeaning(String meaning) {
        this.meaning = meaning;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public int getConfidenceK() {
        return confidenceK;
    }

    public void setConfidenceK(int confidenceK) {
        this.confidenceK = confidenceK;
    }

    public List<String> getPatterns() {
        return patterns;
    }

    public void setPatterns(List<String> patterns) {
        this.patterns = patterns;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
