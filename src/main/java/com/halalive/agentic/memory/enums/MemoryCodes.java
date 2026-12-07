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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 枚举编码注册表：code ↔ enum ↔ name 的唯一转换点。
 *
 * @author devon
 */
public final class MemoryCodes {

    private static final Map<Class<?>, Map<Integer, ? extends MemoryCode>> BY_CODE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Map<String, ? extends MemoryCode>> BY_NAME = new ConcurrentHashMap<>();

    private MemoryCodes() {
    }

    @SuppressWarnings("unchecked")
    public static <E extends Enum<E> & MemoryCode> E of(Class<E> type, int code) {
        Map<Integer, ? extends MemoryCode> map = index(type);
        MemoryCode v = map.get(code);
        if (v == null) {
            throw new IllegalArgumentException("unknown " + type.getSimpleName() + " code=" + code
                    + ", allowed=" + map.keySet());
        }
        return (E) v;
    }

    /** AI 边界：按名字取枚举（大小写不敏感）；未知名字抛异常并带允许值。 */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E> & MemoryCode> E byName(Class<E> type, String name) {
        Map<String, ? extends MemoryCode> map = nameIndex(type);
        MemoryCode v = name == null ? null : map.get(name.trim().toUpperCase());
        if (v == null) {
            throw new IllegalArgumentException("unknown " + type.getSimpleName() + " name=" + name
                    + ", allowed=" + map.keySet());
        }
        return (E) v;
    }

    private static Map<Integer, ? extends MemoryCode> index(Class<?> type) {
        return BY_CODE.computeIfAbsent(type, t -> {
            Map<Integer, MemoryCode> m = new LinkedHashMap<>();
            for (Object o : t.getEnumConstants()) {
                MemoryCode mc = (MemoryCode) o;
                if (m.put(mc.code(), mc) != null) {
                    throw new IllegalStateException("duplicate code " + mc.code() + " in " + t.getSimpleName());
                }
            }
            return Collections.unmodifiableMap(m);
        });
    }

    private static Map<String, ? extends MemoryCode> nameIndex(Class<?> type) {
        return BY_NAME.computeIfAbsent(type, t -> {
            Map<String, MemoryCode> m = new LinkedHashMap<>();
            for (Object o : t.getEnumConstants()) {
                MemoryCode mc = (MemoryCode) o;
                m.put(mc.label().toUpperCase(), mc);
            }
            return Collections.unmodifiableMap(m);
        });
    }
}
