/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.protocol.functioncalling;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 工具调用 JSON 的轻量修复器（只修语法，不改语义）：
 * <ul>
 *   <li>数组/对象里两个值之间缺逗号（如 {@code [{"a":1} {"b":2}]}、{@code {"a":"x" "b":"y"}}）→ 补 {@code ,}；</li>
 *   <li>对象键与值之间缺冒号 → 补 {@code :}；</li>
 *   <li>重复逗号（{@code ,,}）→ 去掉多余的；</li>
 *   <li>字符串里裸换行 → 转义成 {@code \n}；</li>
 *   <li>单引号字符串 → 原样保留（由 Jackson ALLOW_SINGLE_QUOTES 解析）。</li>
 * </ul>
 * 不负责补全被截断的 JSON（缺右括号/缺半截字符串），那种情况由调用方走纠错重试。
 *
 * <p>标准实现（{@code protocol.functioncalling}）。宿主模块（admin / smart-scanner）里同名的旧拷贝
 * 已标 {@code @Deprecated}，新代码用本类。</p>
 */
public final class ToolCallJsonRepair {

    private ToolCallJsonRepair() {
    }

    public static String repair(String s) {
        if (s == null || s.isEmpty()) return s;
        StringBuilder out = new StringBuilder(s.length() + 16);
        Deque<Frame> stack = new ArrayDeque<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                out.append(c);
                i++;
                continue;
            }
            Frame top = stack.peek();

            // 字符串（单引号或双引号）
            if (c == '"' || c == '\'') {
                char quote = c;
                if (top != null && top.kind == '{') {
                    if (top.state == 3) {
                        out.append(',');
                        top.state = 0;
                    } else if (top.state == 1) {
                        out.append(':');
                        top.state = 2;
                    }
                } else if (top != null && top.kind == '[' && top.state == 1) {
                    out.append(',');
                    top.state = 0;
                }
                out.append(quote);
                int j = i + 1;
                boolean closed = false;
                while (j < n) {
                    char d = s.charAt(j);
                    if (d == '\\' && j + 1 < n) {
                        out.append(d).append(s.charAt(j + 1));
                        j += 2;
                        continue;
                    }
                    if (d == quote) {
                        closed = true;
                        j++;
                        break;
                    }
                    if (d == '\n' || d == '\r') {
                        out.append("\\n");
                        j++;
                        continue;
                    }
                    out.append(d);
                    j++;
                }
                if (closed) {
                    out.append(quote);
                }
                i = j;
                if (top != null) {
                    if (top.kind == '[') {
                        top.state = 1;
                    } else {
                        // 0/3 → 读到的是 key；2 → 读到的是 value
                        top.state = (top.state == 2) ? 3 : 1;
                    }
                }
                continue;
            }

            if (c == '{' || c == '[') {
                if (top != null) {
                    if (top.kind == '{') {
                        if (top.state == 3) out.append(',');
                        else if (top.state == 1) out.append(':');
                    } else if (top.kind == '[' && top.state == 1) {
                        out.append(',');
                    }
                }
                out.append(c);
                stack.push(new Frame(c));
                i++;
                continue;
            }

            if (c == '}' || c == ']') {
                if (!stack.isEmpty()) stack.pop();
                out.append(c);
                i++;
                if (!stack.isEmpty()) {
                    Frame p = stack.peek();
                    p.state = (p.kind == '[') ? 1 : 3;
                }
                continue;
            }

            if (c == ',') {
                if (top != null) {
                    // state==0 说明前面没有值（重复逗号 / 开头逗号）→ 丢掉
                    if ((top.kind == '[' && top.state == 0) || (top.kind == '{' && top.state == 0)) {
                        i++;
                        continue;
                    }
                    top.state = 0;
                }
                out.append(c);
                i++;
                continue;
            }

            if (c == ':') {
                if (top != null && top.kind == '{') top.state = 2;
                out.append(c);
                i++;
                continue;
            }

            // 数字 / true / false / null
            if (top != null) {
                if (top.kind == '[' && top.state == 1) {
                    out.append(',');
                } else if (top.kind == '{') {
                    if (top.state == 3) out.append(',');
                    else if (top.state == 1) out.append(':');
                }
            }
            int j = i;
            while (j < n) {
                char d = s.charAt(j);
                if (Character.isWhitespace(d) || d == ',' || d == '}' || d == ']' || d == '{' || d == '['
                        || d == '"' || d == '\'' || d == ':') {
                    break;
                }
                j++;
            }
            if (j == i) {
                // 不认识的字符：原样输出，避免死循环（顺手跳过）
                out.append(c);
                i++;
                continue;
            }
            out.append(s, i, j);
            i = j;
            if (top != null) {
                if (top.kind == '[') top.state = 1;
                else top.state = 3;
            }
        }
        return out.toString();
    }

    private static final class Frame {
        final char kind;
        /** '[' : 0=期待值, 1=值完成期待逗号/']' ; '{' : 0=期待键, 1=键完成期待':', 2=期待值, 3=值完成期待逗号/'}' */
        int state;

        Frame(char kind) {
            this.kind = kind;
        }
    }
}
