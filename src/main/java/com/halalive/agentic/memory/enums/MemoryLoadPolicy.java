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

package com.halalive.agentic.memory.enums;

/**
 * 加载策略（Dimension 5）。code == 优先级 P0..P5，0 最高。
 *
 * @author devon
 */
public enum MemoryLoadPolicy implements MemoryCode {

    ALWAYS(0, "每次执行前强制"),
    ON_STARTUP(1, "启动加载一次"),
    ON_TASK_START(2, "任务开始加载一次"),
    ON_DEMAND(3, "按需检索"),
    LAZY(4, "工具/展开时取"),
    NEVER(5, "不自动加载");

    private final int code;
    private final String desc;

    MemoryLoadPolicy(int code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    @Override
    public int code() {
        return code;
    }

    public String desc() {
        return desc;
    }

    public boolean autoLoadable() {
        return code <= ON_DEMAND.code;
    }
}
