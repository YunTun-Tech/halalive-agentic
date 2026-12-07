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

import java.util.Map;

/**
 * 提示词资产供应端口：按智能体类型解析出可用的 {@link PromptBundle}。
 *
 * <p>实现方（如后台的提示词资产服务）负责分层拼装与失效缓存；框架侧只调用 resolve。</p>
 */
public interface PromptBundleProvider {

    /** 按智能体类型解析提示词；没有可用发布时返回 {@code null}，由调用方决定回退。 */
    PromptBundle resolve(String agentType);

    /** 带上下文（渠道、语言等）的解析，默认忽略上下文。 */
    default PromptBundle resolve(String agentType, Map<String, Object> context) {
        return resolve(agentType);
    }
}
