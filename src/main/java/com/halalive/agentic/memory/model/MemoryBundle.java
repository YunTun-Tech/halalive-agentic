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

package com.halalive.agentic.memory.model;

import com.halalive.agentic.memory.enums.*;

import com.halalive.agentic.memory.enums.MemoryStorageType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一次加载的结果：已排序条目 + 按 meaning 的计数 + 降级标记。
 *
 * @author devon
 */
public final class MemoryBundle {

    private final List<MemoryRecord> records;
    private final Map<Integer, Integer> countsByMeaning;
    private final Set<Integer> degradedTiers;
    private final boolean coldRebuilt;
    private final long elapsedMs;

    private MemoryBundle(Builder b) {
        this.records = List.copyOf(b.records);
        this.countsByMeaning = Collections.unmodifiableMap(new LinkedHashMap<>(b.countsByMeaning));
        this.degradedTiers = Collections.unmodifiableSet(new LinkedHashSet<>(b.degradedTiers));
        this.coldRebuilt = b.coldRebuilt;
        this.elapsedMs = b.elapsedMs;
    }

    public static MemoryBundle empty() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<MemoryRecord> records() { return records; }
    public Map<Integer, Integer> countsByMeaning() { return countsByMeaning; }
    public Set<Integer> degradedTiers() { return degradedTiers; }
    public boolean coldRebuilt() { return coldRebuilt; }
    public long elapsedMs() { return elapsedMs; }

    public static final class Builder {
        private List<MemoryRecord> records = List.of();
        private final Map<Integer, Integer> countsByMeaning = new LinkedHashMap<>();
        private final Set<Integer> degradedTiers = new LinkedHashSet<>();
        private boolean coldRebuilt;
        private long elapsedMs;

        public Builder records(List<MemoryRecord> records) {
            this.records = records;
            this.countsByMeaning.clear();
            for (MemoryRecord r : records) {
                countsByMeaning.merge((int) r.meaningCode(), 1, Integer::sum);
            }
            return this;
        }

        public Builder degraded(MemoryStorageType tier) { this.degradedTiers.add(tier.code()); return this; }
        public Builder coldRebuilt(boolean v) { this.coldRebuilt = v; return this; }
        public Builder elapsedMs(long v) { this.elapsedMs = v; return this; }

        public MemoryBundle build() {
            return new MemoryBundle(this);
        }
    }
}
