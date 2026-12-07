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

/**
 * 写入门禁：来源 × 意义、阈值、只读类型、覆盖门槛。
 *
 * @author devon
 */
public interface MemoryGate {

    enum Decision { ACCEPT, SUPERSEDE, REJECT_KEY, REJECT_SOURCE, REJECT_THRESHOLD, REJECT_READONLY, REJECT_CONFLICT }

    Decision check(MemoryRecord candidate, MemoryRecord existing);
}
