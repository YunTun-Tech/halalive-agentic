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

import com.halalive.agentic.memory.enums.MemoryStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * L3 结构化存储（MySQL）。记录类唯一真源。
 *
 * <p>约定：写入必须带版本；更新用 expectedVersion 做乐观锁；删除是改状态而不是物理删。</p>
 *
 * @author devon
 */
public interface MemoryStore {

    Optional<MemoryRecord> findById(long id);

    /** 按作用域前缀 + meaning + ACTIVE + 未过期查询。path.ancestors() 由调用方传。 */
    List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit);

    /** 按 (空间, 作用域路径, meaning, key) 找当前 ACTIVE 的一条；默认实现扫 find，各自实现可覆写。 */
    default java.util.Optional<MemoryRecord> findByKey(String space, ScopePath path,
                                                       MemorySemanticType meaning, String key) {
        String sp = MemorySpaces.normalize(space);
        return find(path, java.util.List.of(meaning.code()), 200).stream()
                .filter(r -> r.space().equals(sp))
                .filter(r -> r.meaningCode() == meaning.code() && key != null && key.equals(r.key()))
                .findFirst();
    }

    /**
     * 旧签名兼容（无 space 参数）：跨空间按 key 找，调用方自行校验 space。
     *
     * @deprecated 用 {@link #findByKey(String, ScopePath, MemorySemanticType, String)}；
     *             旧签名在单空间部署时行为一致，多空间下可能命中错空间的记录。
     */
    @Deprecated
    default java.util.Optional<MemoryRecord> findByKey(ScopePath path, MemorySemanticType meaning, String key) {
        return find(path, java.util.List.of(meaning.code()), 200).stream()
                .filter(r -> r.meaningCode() == meaning.code() && key != null && key.equals(r.key()))
                .findFirst();
    }

    long insert(MemoryRecord record);

    /** 乐观锁：version 不匹配返回 false，由调用方重读后重试。 */
    boolean update(MemoryRecord record, int expectedVersion);

    int touch(Collection<Long> ids, long at);

    int updateStatus(long id, MemoryStatus status, long at, String actor, String reason);
}
