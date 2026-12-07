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


package com.halalive.agentic.prompt;

/**
 * 提示词回归断言的判定口径端口。
 *
 * <p>框架只负责跑用例、收集输出；「这段输出算不算通过」由接入方决定（例：CRM 的审核口径）。
 * 没有实现时，框架退回只读 JSON 字段的宽松判定。</p>
 */
public interface EvalVerdictPort {

    /** PASS / FAIL / 其它自定义结论，一般直接取输出里的 verdict 字段。 */
    String verdict(String text);

    /** 0-100 的分数；不适用时返回 -1。 */
    int score(String text);

    /** 第一条失败原因；没有返回 {@code null}。 */
    String firstReason(String text);
}
