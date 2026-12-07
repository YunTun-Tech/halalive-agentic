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
 * 记忆的意义类型（Dimension 2）。code 只增不改。
 *
 * @author devon
 */
public enum MemorySemanticType implements MemoryCode {

    FACT(1, "事实"),
    EPISODE(2, "情景事件"),
    RELATION(3, "实体关系"),
    PREFERENCE(4, "偏好"),
    GOAL(5, "目标"),
    PLAN(6, "计划"),
    PROCEDURE(7, "程序性知识"),
    RULE(8, "规则"),
    REFLECTION(9, "反思"),
    DECISION(10, "决策");

    private final int code;
    private final String cn;

    MemorySemanticType(int code, String cn) {
        this.code = code;
        this.cn = cn;
    }

    @Override
    public int code() {
        return code;
    }

    public String cn() {
        return cn;
    }
}
