/*
 * Copyright 2023-2026 halalive.com
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.halalive.agentic.memory.model;

import com.halalive.agentic.memory.enums.*;
import com.halalive.agentic.memory.spi.MemoryAiCodec;

import java.util.Objects;

/**
 * 内存中的记忆对象：字段全部存数值编码（byte / short / long），不存枚举名。
 *
 * <p>AI 边界（提示词、工具参数、抽取结果）只认 {@code name()}；进入本对象时立刻转 code，
 * 出站时再经 {@link MemoryAiCodec} 转回名称。这样：
 * <ul>
 *   <li>内存/Redis/MySQL 里没有字符串枚举，比较与索引都是整数；</li>
 *   <li>枚举改名不影响存量数据（code 不变）；</li>
 *   <li>AI 永远看不到 1/2/3，避免它自己编数字。</li>
 * </ul>
 *
 * @author devon
 */
public final class MemoryRecord {

    // ==================== 一、身份与归属 ====================

    /** 主键（雪花 ID）。0 = 尚未落库，由存储层 insert 后回填；跨库/跨库表都用它做引用。 */
    private final long id;

    /**
     * 物理空间（namespace）：记忆落在哪个存储空间，与租户（逻辑租户）正交。
     * 取值见 {@link MemorySpaces}：default / cs / trade / retail / marketing / sandbox。
     * 作用：Redis 前缀 {@code agentic:mem:<space>:…}、MySQL 分区/表前缀、向量 collection、ES index 都按它隔离。
     * 不可变：同一份记忆换空间 = 复制 + 撤销，不是改字段。
     */
    private final String space;

    /** 租户 ID（多租户隔离）。单租户部署固定为 1；跨租户永不共享。 */
    private final long tenantId;

    /**
     * 作用域编码，见 {@link MemoryScopeType}。
     * 取值 1–10：1 GLOBAL · 2 TENANT · 3 TEAM · 4 USER · 5 AGENT · 6 WORKSPACE · 7 CUSTOMER · 8 CONTACT · 9 TASK · 10 SESSION。
     * 必填（0 = 未设置，构造即抛）；数值越大越具体，覆盖优先级越高。
     */
    private final byte scope;

    /**
     * 作用域对象主键：与 {@link #scope} 配对使用。
     * CUSTOMER → 客户 ID；CONTACT → 联系人 ID；SESSION → 会话 ID；TASK → 任务 ID；
     * GLOBAL / TENANT / TEAM 这类组织级通常为 0（由 {@link #scopePath} 表达归属）。
     */
    private final long scopeRefId;

    /**
     * 物化作用域路径，形如 {@code /t:halalive/team:cs/u:1001/cust:42/contact:9}。
     * 读取时取它的全部前缀做 {@code IN} 查询；空值统一落为 {@code "/"}。
     * 注意：路径段顺序固定（GLOBAL→…→SESSION），未绑定的级别整段跳过。
     */
    private final String scopePath;

    // ==================== 二、意义 / 时间 / 存储 / 加载 ====================

    /**
     * 意义类型编码，见 {@link MemorySemanticType}。
     * 取值 1–10：1 FACT · 2 EPISODE · 3 RELATION · 4 PREFERENCE · 5 GOAL ·
     * 6 PLAN · 7 PROCEDURE · 8 RULE · 9 REFLECTION · 10 DECISION。
     * 必填；决定默认权重、默认 TTL、冲突语义（覆盖/累加/追加）与允许的来源。
     */
    private final byte meaning;

    /**
     * 生命周期编码，见 {@link MemoryLifecycleType}。
     * 取值 1–5：1 EPHEMERAL（步骤内）· 2 SHORT_TERM（会话/任务）· 3 MEDIUM_TERM（数天–数月）·
     * 4 LONG_TERM（长期，需续期）· 5 PERSISTENT（持续约束，只能撤销）。
     * 默认 4；决定载体与清理方式。
     */
    private final byte lifecycle;

    /**
     * 存储层编码，见 {@link MemoryStorageType}。
     * 取值 0–6：0 RUNTIME(L0) · 1 REDIS(L1) · 2 WORKSPACE(L2) · 3 OBJECT_STORAGE(L2) ·
     * 4 MYSQL(L3) · 5 VECTOR_INDEX(L4) · 6 GRAPH_INDEX(L5)。
     * 可为 -1（未设置）：构造时按 lifecycle 推导（EPHEMERAL→L0、SHORT_TERM→L1、其余→L3）。
     * 约束：L4/L5 是派生层，不能作为主存储。
     */
    private final byte storage;

    /**
     * 加载策略编码，见 {@link MemoryLoadPolicy}。
     * 取值 0–5：0 ALWAYS(P0) · 1 ON_STARTUP(P1) · 2 ON_TASK_START(P2) ·
     * 3 ON_DEMAND(P3) · 4 LAZY(P4) · 5 NEVER(P5)。
     * 默认 3；P0 每轮必注入且抗预算，P5 永不进 prompt。
     */
    private final byte loadPolicy;

    // ==================== 三、可信度 ====================

    /**
     * 认知来源编码，见 {@link MemorySourceType}。
     * 取值 1–5：1 EXPLICIT（用户原话）· 2 OBSERVED（系统观察）· 3 DERIVED（多事实推导）·
     * 4 INFERRED（AI 推测）· 5 VERIFIED（人工核实）。
     * 默认 4；决定默认置信度，也决定「能写成哪类 meaning」（INFERRED 不能写 FACT/RULE）。
     */
    private final byte source;

    /**
     * 置信度，千分制 0–1000（1000 = 100%）。
     * 默认取来源默认值：EXPLICIT 950 / OBSERVED 900 / DERIVED 750 / INFERRED 550 / VERIFIED 1000。
     * 用 short 而不是 double：避免浮点相等比较，也和 DB 的 confidence_k 列一一对应。
     */
    private final short confidenceK;

    /**
     * 重要度，千分制 0–1000。
     * 默认取意义默认值：RULE 950 / PROCEDURE 900 / GOAL 850 / FACT 800 / DECISION 800 /
     * RELATION 750 / PLAN 700 / PREFERENCE 600 / EPISODE 550 / REFLECTION 500。
     * 排序分 = 0.45*importance + 0.25*confidence + 0.2*recency + 0.1*relevance。
     */
    private final short importanceK;

    /**
     * 生命周期状态编码，见 {@link MemoryStatus}。
     * 取值 1–7：1 CREATED · 2 VALIDATING · 3 ACTIVE · 4 UPDATED · 5 EXPIRED · 6 ARCHIVED · 7 DELETED。
     * 默认 1；只有 3 ACTIVE 参与检索，归档/删除的一律走 P5。
     */
    private final byte status;

    /** 版本号：新建为 1；每次被新版本替换 +1，旧行转 ARCHIVED 并用 {@code superseded_by} 指向新行。 */
    private final int version;

    // ==================== 四、有效期 ====================

    /** 生效时间（epoch millis）；0 表示立即生效/未设置。 */
    private final long validFrom;

    /**
     * 失效时间（epoch millis）；0 表示无期限。
     * PERSISTENT 必须为 0（持续约束只能显式撤销，不靠到期）；其余到期转 EXPIRED。
     */
    private final long validTo;

    // ==================== 五、载荷 ====================

    /**
     * 稳定键（白名单内），与 meaning 一起构成唯一性：
     * rule_dietary_pork · price_band · tone_retail · order_123456 · rel_A_manager_B · gap_5c1f0a9b3e2d。
     * 不允许模型自由发明新 key。
     */
    private final String key;

    /** 取值正文：用户原话或规则文本，不翻译；关系类存 JSON（subject/predicate/object）。 */
    private final String value;

    /** 内容语言：zh / en / ar；用于多语言偏好匹配，空串表示未知。 */
    private final String lang;

    /** 证据：来源会话（session:900001）或工具回执摘要，供审计与回溯，不参与注入。 */
    private final String evidence;

    /** 创建时间（epoch millis），由存储层回填；内存对象构造时为 0。 */
    private final long createdAt;

    /** 最后更新时间（epoch millis），由存储层回填；替换/命中都会刷新。 */
    private final long updatedAt;

    /** 命中次数：每次被加载 +1；长期记忆 180 天无命中则降权（importance×0.8）。 */
    private final int hitCount;

    private MemoryRecord(Builder b) {
        if (b.scope == 0) {
            throw new IllegalArgumentException("scope not set (MemoryScopeType code required)");
        }
        if (b.meaning == 0) {
            throw new IllegalArgumentException("meaning not set (MemorySemanticType code required)");
        }
        MemoryCodes.of(MemoryScopeType.class, b.scope);
        MemoryCodes.of(MemorySemanticType.class, b.meaning);
        MemoryLifecycleType lc = MemoryCodes.of(MemoryLifecycleType.class, b.lifecycle);
        // storage 不是必填：未设置（-1）时按 lifecycle 推导，避免 byte 默认 0 = RUNTIME 被误当成 L0
        byte storageCode = b.storage < 0 ? (byte) defaultStorage(lc).code() : b.storage;
        MemoryStorageType st = MemoryCodes.of(MemoryStorageType.class, storageCode);
        MemoryCodes.of(MemoryLoadPolicy.class, b.loadPolicy);
        MemoryCodes.of(MemorySourceType.class, b.source);
        MemoryCodes.of(MemoryStatus.class, b.status);
        if (st.level() > 3) {
            throw new IllegalArgumentException("L4/L5 are derived, cannot be primary storage: " + st);
        }
        if (b.lifecycle == MemoryLifecycleType.EPHEMERAL.code() && st.level() != 0) {
            throw new IllegalArgumentException("EPHEMERAL must stay in L0");
        }
        if (b.lifecycle == MemoryLifecycleType.PERSISTENT.code() && b.validTo != 0) {
            throw new IllegalArgumentException("PERSISTENT cannot carry validTo");
        }
        if (b.confidenceK < 0 || b.confidenceK > 1000 || b.importanceK < 0 || b.importanceK > 1000) {
            throw new IllegalArgumentException("confidence/importance must be 0..1000");
        }
        if (b.key == null || b.key.isBlank()) {
            throw new IllegalArgumentException("key required");
        }

        this.id = b.id;
        this.space = MemorySpaces.normalize(b.space);
        this.tenantId = b.tenantId;
        this.scope = b.scope;
        this.scopeRefId = b.scopeRefId;
        this.scopePath = b.scopePath == null ? "/" : b.scopePath;
        this.meaning = b.meaning;
        this.lifecycle = b.lifecycle;
        this.storage = storageCode;
        this.loadPolicy = b.loadPolicy;
        this.source = b.source;
        this.confidenceK = b.confidenceK;
        this.importanceK = b.importanceK;
        this.status = b.status;
        this.version = b.version;
        this.validFrom = b.validFrom;
        this.validTo = b.validTo;
        this.key = b.key;
        this.value = b.value;
        this.lang = b.lang;
        this.evidence = b.evidence;
        this.createdAt = b.createdAt;
        this.updatedAt = b.updatedAt;
        this.hitCount = b.hitCount;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** 复制为新 Builder（改 id / 升版本 / 换状态时用），避免存储层手动拼 23 个字段。 */
    public Builder toBuilder() {
        return new Builder()
                .id(id).space(space).tenantId(tenantId)
                .scope(MemoryCodes.of(MemoryScopeType.class, scope)).scopeRefId(scopeRefId)
                .scopePath(scopePath == null ? null : ScopePath.of(scopePath))
                .meaning(MemoryCodes.of(MemorySemanticType.class, meaning))
                .lifecycle(MemoryCodes.of(MemoryLifecycleType.class, lifecycle))
                .storage(MemoryCodes.of(MemoryStorageType.class, storage))
                .loadPolicy(MemoryCodes.of(MemoryLoadPolicy.class, loadPolicy))
                .source(MemoryCodes.of(MemorySourceType.class, source))
                .confidenceK(confidenceK).importanceK(importanceK)
                .status(MemoryCodes.of(MemoryStatus.class, status))
                .version(version).validFrom(validFrom).validTo(validTo)
                .key(key).value(value).lang(lang).evidence(evidence)
                .createdAt(createdAt).updatedAt(updatedAt).hitCount(hitCount);
    }

    /** 未显式指定存储层时的默认落点：瞬时→L0、短期→L1、其余→L3。 */
    public static MemoryStorageType defaultStorage(MemoryLifecycleType lifecycle) {
        switch (lifecycle) {
            case EPHEMERAL:
                return MemoryStorageType.RUNTIME;
            case SHORT_TERM:
                return MemoryStorageType.REDIS;
            default:
                return MemoryStorageType.MYSQL;
        }
    }

    // ---- 编码 ----
    public long id() { return id; }
    public String space() { return space; }
    public long tenantId() { return tenantId; }
    public byte scopeCode() { return scope; }
    public long scopeRefId() { return scopeRefId; }
    public String scopePath() { return scopePath; }
    public byte meaningCode() { return meaning; }
    public byte lifecycleCode() { return lifecycle; }
    public byte storageCode() { return storage; }
    public byte loadPolicyCode() { return loadPolicy; }
    public byte sourceCode() { return source; }
    public short confidenceK() { return confidenceK; }
    public short importanceK() { return importanceK; }
    public byte statusCode() { return status; }
    public int version() { return version; }
    public long validFrom() { return validFrom; }
    public long validTo() { return validTo; }
    public String key() { return key; }
    public String value() { return value; }
    public String lang() { return lang; }
    public String evidence() { return evidence; }
    public long createdAt() { return createdAt; }
    public long updatedAt() { return updatedAt; }
    public int hitCount() { return hitCount; }

    // ---- 语义访问（只读解码，不改变存储形态） ----
    public MemoryScopeType scope() { return MemoryCodes.of(MemoryScopeType.class, scope); }
    public MemorySemanticType meaning() { return MemoryCodes.of(MemorySemanticType.class, meaning); }
    public MemoryLifecycleType lifecycle() { return MemoryCodes.of(MemoryLifecycleType.class, lifecycle); }
    public MemoryStorageType storage() { return MemoryCodes.of(MemoryStorageType.class, storage); }
    public MemoryLoadPolicy loadPolicy() { return MemoryCodes.of(MemoryLoadPolicy.class, loadPolicy); }
    public MemorySourceType source() { return MemoryCodes.of(MemorySourceType.class, source); }
    public MemoryStatus status() { return MemoryCodes.of(MemoryStatus.class, status); }

    public double confidence() { return confidenceK / 1000.0; }
    public double importance() { return importanceK / 1000.0; }

    public boolean searchable() {
        return status().searchable();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof MemoryRecord)) {
            return false;
        }
        MemoryRecord r = (MemoryRecord) o;
        return id == r.id && version == r.version;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, version);
    }

    @Override
    public String toString() {
        return "MemoryRecord{" + space + ":" + scope().name() + "/" + meaning().name()
                + " key=" + key + " v" + version + " status=" + status().name() + "}";
    }

    public static final class Builder {

        /** 主键；新建记录不填，insert 后回填。 */
        private long id;

        /** 物理空间；默认 default，写入时规范化为小写。 */
        private String space = MemorySpaces.DEFAULT;

        /** 租户 ID；单租户固定 1。 */
        private long tenantId;

        /** 作用域编码；必填（0 = 未设置，build 时抛 "scope not set"）。 */
        private byte scope;

        /** 作用域对象主键；组织级可留 0，由 scopePath 表达归属。 */
        private long scopeRefId;

        /** 物化路径；不填或传 null 时落为 "/"。 */
        private String scopePath;

        /** 意义类型编码；必填（0 = 未设置，build 时抛 "meaning not set"）。 */
        private byte meaning;

        /** 生命周期编码；默认 4 LONG_TERM（最常用），瞬时/短期需显式指定。 */
        private byte lifecycle = (byte) MemoryLifecycleType.LONG_TERM.code();

        /** 存储层编码；默认 -1 = 未设置，build 时按 lifecycle 推导（0 是合法值 RUNTIME，不能当"未设置"）。 */
        private byte storage = -1;

        /** 加载策略编码；默认 3 ON_DEMAND。规则类必须显式改成 0 ALWAYS。 */
        private byte loadPolicy = (byte) MemoryLoadPolicy.ON_DEMAND.code();

        /** 认知来源编码；默认 4 INFERRED（最保守，宁可低置信也不冒充事实）。 */
        private byte source = (byte) MemorySourceType.INFERRED.code();

        /** 置信度千分制；默认 550（对应 INFERRED）；EXPLICIT 建议 950，VERIFIED 1000。 */
        private short confidenceK = 550;

        /** 重要度千分制；默认 500；实际写入时按 Meaning 默认值覆盖（RULE 950、FACT 800…）。 */
        private short importanceK = 500;

        /** 状态编码；默认 1 CREATED，经校验后才置 3 ACTIVE。 */
        private byte status = (byte) MemoryStatus.CREATED.code();

        /** 版本号；新建为 1，替换时由存储层 +1。 */
        private int version = 1;

        /** 生效时间 epoch millis；0 = 立即生效。 */
        private long validFrom;

        /** 失效时间 epoch millis；0 = 无期限；PERSISTENT 必须为 0。 */
        private long validTo;

        /** 稳定键（白名单内）；必填，不能为空串。 */
        private String key;

        /** 取值正文；关系类为 JSON。 */
        private String value;

        /** 内容语言 zh/en/ar；可空。 */
        private String lang;

        /** 证据：sessionId 或工具回执摘要；可空。 */
        private String evidence;

        /** 创建时间；由存储层回填，内存构造时 0。 */
        private long createdAt;

        /** 更新时间；由存储层回填，内存构造时 0。 */
        private long updatedAt;

        /** 命中次数；由存储层累加，内存构造时 0。 */
        private int hitCount;

        public Builder id(long id) { this.id = id; return this; }
        public Builder space(String space) { this.space = space; return this; }

        public Builder tenantId(long tenantId) { this.tenantId = tenantId; return this; }
        public Builder scope(MemoryScopeType t) { this.scope = (byte) t.code(); return this; }
        public Builder scopeRefId(long id) { this.scopeRefId = id; return this; }
        public Builder scopePath(ScopePath p) { this.scopePath = p == null ? null : p.value(); return this; }
        public Builder meaning(MemorySemanticType t) { this.meaning = (byte) t.code(); return this; }
        public Builder lifecycle(MemoryLifecycleType t) { this.lifecycle = (byte) t.code(); return this; }
        public Builder storage(MemoryStorageType t) { this.storage = (byte) t.code(); return this; }
        public Builder loadPolicy(MemoryLoadPolicy p) { this.loadPolicy = (byte) p.code(); return this; }
        public Builder source(MemorySourceType s) { this.source = (byte) s.code(); return this; }
        public Builder confidenceK(int k) { this.confidenceK = (short) k; return this; }
        public Builder importanceK(int k) { this.importanceK = (short) k; return this; }
        public Builder status(MemoryStatus s) { this.status = (byte) s.code(); return this; }
        public Builder version(int version) { this.version = version; return this; }
        public Builder validFrom(long validFrom) { this.validFrom = validFrom; return this; }
        public Builder validTo(long validTo) { this.validTo = validTo; return this; }
        public Builder key(String key) { this.key = key; return this; }
        public Builder value(String value) { this.value = value; return this; }
        public Builder lang(String lang) { this.lang = lang; return this; }
        public Builder evidence(String evidence) { this.evidence = evidence; return this; }
        public Builder createdAt(long t) { this.createdAt = t; return this; }
        public Builder updatedAt(long t) { this.updatedAt = t; return this; }
        public Builder hitCount(int n) { this.hitCount = n; return this; }

        public MemoryRecord build() {
            return new MemoryRecord(this);
        }
    }
}
