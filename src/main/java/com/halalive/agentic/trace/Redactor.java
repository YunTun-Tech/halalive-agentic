/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.regex.Pattern;

/** span 摘要脱敏：邮箱/手机号/密钥掩码 + 截断。 */
public final class Redactor {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?\\d[\\d\\-\\s]{7,}\\d)(?!\\d)");
    private static final Pattern KEY = Pattern.compile("(sk-[A-Za-z0-9]{6,}|Bearer\\s+[A-Za-z0-9._\\-]{8,})");

    private Redactor() {
    }

    public static String clip(String text, int max) {
        if (text == null) {
            return null;
        }
        String v = text.replace('\n', ' ').trim();
        return v.length() <= max ? v : v.substring(0, Math.max(0, max - 1)) + "…";
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String s = EMAIL.matcher(text).replaceAll("[email]");
        s = PHONE.matcher(s).replaceAll("[phone]");
        s = KEY.matcher(s).replaceAll("[key]");
        return s;
    }

    /** 脱敏 + 截断，给 span attributes 用。 */
    public static String summary(String text, int max) {
        return clip(redact(text), max);
    }
}
