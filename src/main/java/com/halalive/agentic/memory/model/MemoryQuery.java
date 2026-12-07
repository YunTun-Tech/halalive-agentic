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

import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemorySemanticType;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 一次记忆读取请求。全部字段用编码，AI 侧不直接构造。
 *
 * @author devon
 */
public final class MemoryQuery {

    /** 物理空间：只在这一个空间内检索，跨空间不可见。 */
    private final String space;

    private final ScopePath path;
    private final Set<Integer> meanings;
    private final Set<Integer> loadPolicies;
    private final String text;
    private final int limit;
    private final long now;

    private MemoryQuery(Builder b) {
        this.space = MemorySpaces.normalize(b.space);
        this.path = b.path == null ? ScopePath.root() : b.path;
        this.meanings = Collections.unmodifiableSet(new LinkedHashSet<>(b.meanings));
        this.loadPolicies = Collections.unmodifiableSet(new LinkedHashSet<>(b.loadPolicies));
        this.text = b.text;
        this.limit = b.limit <= 0 ? 30 : b.limit;
        this.now = b.now == 0 ? System.currentTimeMillis() : b.now;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String space() {
        return space;
    }

    public ScopePath path() {
        return path;
    }

    public Set<Integer> meanings() {
        return meanings;
    }

    public Set<Integer> loadPolicies() {
        return loadPolicies;
    }

    public String text() {
        return text;
    }

    public int limit() {
        return limit;
    }

    public long now() {
        return now;
    }

    public static final class Builder {
        /** 物理空间；默认 default。 */
        private String space = MemorySpaces.DEFAULT;

        private ScopePath path;
        private final Set<Integer> meanings = new LinkedHashSet<>();
        private final Set<Integer> loadPolicies = new LinkedHashSet<>();
        private String text;
        private int limit = 30;
        private long now;

        public Builder space(String space) {
            this.space = space;
            return this;
        }

        public Builder path(ScopePath path) {
            this.path = path;
            return this;
        }

        public Builder meaning(MemorySemanticType t) {
            this.meanings.add(t.code());
            return this;
        }

        public Builder loadPolicy(MemoryLoadPolicy p) {
            this.loadPolicies.add(p.code());
            return this;
        }

        public Builder text(String text) {
            this.text = text;
            return this;
        }

        public Builder limit(int limit) {
            this.limit = limit;
            return this;
        }

        public Builder now(long now) {
            this.now = now;
            return this;
        }

        public MemoryQuery build() {
            return new MemoryQuery(this);
        }
    }
}
