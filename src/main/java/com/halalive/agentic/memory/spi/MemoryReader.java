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

package com.halalive.agentic.memory.spi;

import com.halalive.agentic.memory.enums.*;
import com.halalive.agentic.memory.model.*;

import java.util.Optional;

/**
 * 取：按加载策略 P0–P5 组装一次上下文所需的记忆。
 *
 * @author devon
 */
public interface MemoryReader {

    /**
     * P0 必取、P1/P2 走缓存、P3 检索、P4 不取、P5 过滤；
     * 任一层失败只标记 degraded，不抛。
     */
    MemoryBundle load(MemoryQuery query);

    /** 单条读取，带作用域校验（非前缀路径返回 empty）。 */
    Optional<MemoryRecord> get(long id, ScopePath path);
}
