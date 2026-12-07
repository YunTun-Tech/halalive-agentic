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

import com.halalive.agentic.memory.enums.MemoryScopeType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 记忆地址：/t:halalive/team:cs/u:1001/cust:42/contact:9/session:900001
 *
 * <p>不变式：段按 {@link MemoryScopeType#code()} 升序；未绑定级别整段跳过。
 * 读取时取全部前缀（ancestors），写入时只能写已绑定且不深于当前的级别。</p>
 *
 * @author devon
 */
public final class ScopePath {

    private final List<Segment> segments;
    private final String value;

    private ScopePath(List<Segment> segments) {
        this.segments = Collections.unmodifiableList(segments);
        this.value = render(segments);
    }

    public static ScopePath root() {
        return new ScopePath(List.of());
    }

    public static ScopePath of(String raw) {
        if (raw == null || raw.isBlank() || "/".equals(raw.trim())) {
            return root();
        }
        List<Segment> list = new ArrayList<>();
        for (String part : raw.trim().split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            int i = part.indexOf(':');
            if (i <= 0) {
                throw new IllegalArgumentException("bad segment: " + part);
            }
            list.add(new Segment(part.substring(0, i), part.substring(i + 1)));
        }
        return new ScopePath(list);
    }

    public static Builder builder() {
        return new Builder();
    }

    public String value() {
        return value;
    }

    public int depth() {
        return segments.size();
    }

    public List<Segment> segments() {
        return segments;
    }

    /** 含自身，由短到长。 */
    public List<String> ancestors() {
        List<String> out = new ArrayList<>(segments.size());
        StringBuilder sb = new StringBuilder();
        for (Segment s : segments) {
            sb.append('/').append(s.key()).append(':').append(s.id());
            out.add(sb.toString());
        }
        return out;
    }

    public ScopePath child(MemoryScopeType type, String id) {
        return builder().appendAll(segments).append(type, id).build();
    }

    @Override
    public String toString() {
        return value;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ScopePath && value.equals(((ScopePath) o).value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    private static String render(List<Segment> segments) {
        if (segments.isEmpty()) {
            return "/";
        }
        StringBuilder sb = new StringBuilder();
        for (Segment s : segments) {
            sb.append('/').append(s.key()).append(':').append(s.id());
        }
        return sb.toString();
    }

    /** 一段：kind + id，如 team:cs。 */
    public static final class Segment {
        private final String key;
        private final String id;

        Segment(String key, String id) {
            this.key = Objects.requireNonNull(key);
            this.id = Objects.requireNonNull(id);
        }

        public String key() {
            return key;
        }

        public String id() {
            return id;
        }
    }

    public static final class Builder {
        private final List<Segment> list = new ArrayList<>();
        private int lastCode = 0;

        public Builder append(MemoryScopeType type, String id) {
            if (id == null || id.isBlank()) {
                return this;                       // 未绑定 → 跳过
            }
            if (type.code() <= lastCode) {
                throw new IllegalArgumentException("scope out of order: " + type + " after code " + lastCode);
            }
            list.add(new Segment(type.segment(), id));
            lastCode = type.code();
            return this;
        }

        Builder appendAll(List<Segment> segments) {
            for (Segment s : segments) {
                list.add(s);
                lastCode = Math.max(lastCode, codeOf(s.key()));
            }
            return this;
        }

        public ScopePath build() {
            return new ScopePath(new ArrayList<>(list));
        }

        private int codeOf(String key) {
            for (MemoryScopeType t : MemoryScopeType.values()) {
                if (t.segment().equals(key)) {
                    return t.code();
                }
            }
            return 0;
        }
    }
}
