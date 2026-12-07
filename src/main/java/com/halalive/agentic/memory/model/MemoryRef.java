package com.halalive.agentic.memory.model;

import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemoryCodes;

import java.util.Objects;

/**
 * 记忆的派生引用（只读）：把"在哪 + 是什么"压成一个可读、可解析、可做日志/Redis 键的字符串。
 *
 * <p>格式：{@code <space>:/<scopePath>#<MEANING>#<key>}，例如</p>
 * <pre>cs:/t:halalive/cust:42#RULE#rule_dietary_pork</pre>
 *
 * <p>注意：引用只编进<b>身份</b>（空间/作用域/意义/key），生命周期、存储层、来源等可变维度
 * 不进来——它们一改，引用不该变，唯一键也不该变。</p>
 *
 * @author devon
 */
public final class MemoryRef {

    private final String space;
    private final String scopePath;
    private final MemorySemanticType meaning;
    private final String key;

    private MemoryRef(String space, String scopePath, MemorySemanticType meaning, String key) {
        this.space = space;
        this.scopePath = scopePath;
        this.meaning = meaning;
        this.key = key;
    }

    /** 从记录派生。 */
    public static MemoryRef of(MemoryRecord r) {
        return new MemoryRef(r.space(), r.scopePath(), r.meaning(), r.key());
    }

    /** 解析 {@code space:/path#MEANING#key}；格式错误抛 IllegalArgumentException。 */
    public static MemoryRef parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("ref is null");
        }
        int colon = raw.indexOf(':');
        int hash1 = raw.indexOf('#');
        int hash2 = raw.lastIndexOf('#');
        if (colon <= 0 || hash1 <= colon || hash2 <= hash1) {
            throw new IllegalArgumentException("bad memory ref: " + raw);
        }
        String space = MemorySpaces.normalize(raw.substring(0, colon));
        String path = raw.substring(colon + 1, hash1);
        String name = raw.substring(hash1 + 1, hash2);
        String key = raw.substring(hash2 + 1);
        if (path.isBlank() || key.isBlank()) {
            throw new IllegalArgumentException("bad memory ref: " + raw);
        }
        return new MemoryRef(space, path, MemoryCodes.byName(MemorySemanticType.class, name), key);
    }

    public String format() {
        return space + ":" + scopePath + "#" + meaning.name() + "#" + key;
    }

    public String space() {
        return space;
    }

    public String scopePath() {
        return scopePath;
    }

    public MemorySemanticType meaning() {
        return meaning;
    }

    public String key() {
        return key;
    }

    /** 跨空间读取的第一道比较：空间不同，视为不存在。 */
    public boolean sameSpace(String other) {
        return space.equals(MemorySpaces.normalize(other));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MemoryRef)) {
            return false;
        }
        MemoryRef that = (MemoryRef) o;
        return space.equals(that.space) && scopePath.equals(that.scopePath)
                && meaning == that.meaning && key.equals(that.key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(space, scopePath, meaning, key);
    }

    @Override
    public String toString() {
        return format();
    }
}
