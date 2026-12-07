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
 * 存：门禁 → 去重/版本 → 写 L3 → outbox（异步补 L2/L4/L5）。
 *
 * @author devon
 */
public interface MemoryWriter {

    /**
     * 写入或覆盖一条记忆。
     *
     * @return 记录 id；被门禁拒绝时返回 0 并写审计
     */
    long remember(MemoryRecord candidate);

    /** 版本替换：旧行 ARCHIVED + supersededBy，新行 ACTIVE 且 version+1。 */
    long supersede(long oldId, MemoryRecord next);

    /** 仅 PERSISTENT：解除约束（REVOKED → ARCHIVED），必须带原因。 */
    void revoke(long id, String actor, String reason);
}
