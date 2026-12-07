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

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * L1 缓存（Redis）：会话热窗口、P1/P2 作用域快照、任务锁。
 *
 * @author devon
 */
public interface MemoryCache {

    Optional<SessionWindow> window(long sessionRefId);

    void appendTurn(long sessionRefId, MemoryTurn turn, int maxTurns, Duration ttl);

    Optional<List<MemoryRecord>> getScope(String cacheKey);

    void putScope(String cacheKey, List<MemoryRecord> records, Duration ttl);

    void invalidate(String cacheKey);

    boolean tryLock(String key, Duration ttl);

    void unlock(String key);
}
