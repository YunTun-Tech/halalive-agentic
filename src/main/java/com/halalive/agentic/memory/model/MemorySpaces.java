package com.halalive.agentic.memory.model;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 物理空间（namespace）登记表。
 *
 * <p>空间是"记忆存在哪"的隔离单位，和 {@code tenantId}（逻辑租户）正交：
 * 同一租户可以在多个空间里各有一套记忆；跨空间默认不可见。</p>
 *
 * <p>各层的落地形态：</p>
 * <ul>
 *   <li>Redis：{@code agentic:mem:<space>:<scopeCode>:<refId>}</li>
 *   <li>MySQL：{@code space_code} 列 + 唯一键 {@code uk_space(space_code, scope_path, memory_key, meaning_code)}</li>
 *   <li>向量：collection {@code mem_<space>}；全文：index {@code mem-<space>}</li>
 * </ul>
 *
 * <p>空间用字符串而不是枚举：业务域会持续增加，而字符串不需要维护 code 序列；
 * 名称只增不改，改名等于迁移。</p>
 *
 * @author devon
 */
public final class MemorySpaces {

    /** 默认空间：未指定时落这里（单业务部署）。 */
    public static final String DEFAULT = "default";

    /** 客服域：会话上下文、客户偏好、话术规则。 */
    public static final String CS = "cs";

    /** 外贸批发域：买家画像、报价、跟单。 */
    public static final String TRADE = "trade";

    /** 零售域：商品偏好、订单、售后。 */
    public static final String RETAIL = "retail";

    /** 市场投放域：广告素材、投放结论。 */
    public static final String MARKETING = "marketing";

    /** 沙箱：测试/回放，永不与线上共享索引。 */
    public static final String SANDBOX = "sandbox";

    /** 已登记空间（仅用于校验与后台下拉，不限制新增）。 */
    public static final Set<String> KNOWN = Set.of(DEFAULT, CS, TRADE, RETAIL, MARKETING, SANDBOX);

    private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9_-]{0,31}");

    private MemorySpaces() {
    }

    /**
     * 规范化空间名：空 → default；去空白、转小写；非法字符抛异常。
     *
     * @throws IllegalArgumentException 含大写以外非法字符或超长（32）
     */
    public static String normalize(String space) {
        if (space == null || space.isBlank()) {
            return DEFAULT;
        }
        String s = space.trim().toLowerCase(Locale.ROOT);
        if (!FORMAT.matcher(s).matches()) {
            throw new IllegalArgumentException("invalid memory space: " + space);
        }
        return s;
    }

    /** 是否已登记（未登记也允许使用，仅提示）。 */
    public static boolean known(String space) {
        return KNOWN.contains(normalize(space));
    }
}
