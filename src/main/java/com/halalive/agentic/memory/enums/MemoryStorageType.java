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
 * 物理存储层（Dimension 4）。code 是稳定标识，level 才是 L0–L5 语义层；
 * WORKSPACE 与 OBJECT_STORAGE 同属 L2。
 *
 * @author devon
 */
public enum MemoryStorageType implements MemoryCode {

    RUNTIME(0, 0),
    REDIS(1, 1),
    WORKSPACE(2, 2),
    OBJECT_STORAGE(3, 2),
    MYSQL(4, 3),
    VECTOR_INDEX(5, 4),
    GRAPH_INDEX(6, 5);

    private final int code;
    private final int level;

    MemoryStorageType(int code, int level) {
        this.code = code;
        this.level = level;
    }

    @Override
    public int code() {
        return code;
    }

    public int level() {
        return level;
    }

    public String levelName() {
        return "L" + level;
    }
}
