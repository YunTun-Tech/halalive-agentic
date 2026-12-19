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

package com.halalive.agentic.dispatch;

import com.halalive.agentic.blueprint.AgentBlueprint;
import com.halalive.agentic.memory.runtime.MemoryModules;

/**
 * 记忆模块供给器：宿主按蓝图声明（space / tenantId / promptCharBudget）装配持久化记忆，
 * 例如 MySQL + Redis + Markdown；返回 null 时退回框架默认的进程内实现。
 *
 * <p>生命周期归 {@code BusinessAgent}：传入的模块会在 {@code close()} 时关闭
 * （{@code ScheduledMemoryFlusher.close()} 会先 flush 再停线程），因此供给器每次
 * 应返回一个独立的 {@link MemoryModules} 实例，不要缓存共享单例。</p>
 */
@FunctionalInterface
public interface MemoryModulesProvider {

    /**
     * @param blueprint 智能体蓝图（space / tenantId / options.promptCharBudget）
     * @return 该次执行使用的记忆模块；null = 框架默认内存实现
     */
    MemoryModules modulesFor(AgentBlueprint blueprint);
}
