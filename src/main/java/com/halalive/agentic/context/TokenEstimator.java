/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.context;

/**
 * Token 粗估：不引 tokenizer 依赖，按字符类型折算。
 *
 * <p>拉丁字符约 4 字符/token；中日韩约 1.5 字符/token。误差 ±20%，
 * 用于预算裁剪足够——真值只有在供应商返回 usage 时才准确。</p>
 *
 * @author devon
 */
public final class TokenEstimator {

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                cjk++;
            } else {
                other++;
            }
        }
        return (int) Math.ceil(cjk / 1.5 + other / 4.0);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)      // 汉字
                || (c >= 0x3040 && c <= 0x30FF)  // 日文
                || (c >= 0xAC00 && c <= 0xD7AF)  // 韩文
                || (c >= 0x0600 && c <= 0x06FF); // 阿拉伯文
    }
}
