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

import java.util.List;

/**
 * L4 检索索引（全文/向量）。派生层：可全量重建，不得作为真源。
 *
 * @author devon
 */
public interface MemoryIndexer {

    enum IndexState { NONE, PENDING, INDEXED, FAILED }

    void index(MemoryRecord record);

    void delete(long id);

    void rebuild(List<Long> ids);

    IndexState state(long id);
}
