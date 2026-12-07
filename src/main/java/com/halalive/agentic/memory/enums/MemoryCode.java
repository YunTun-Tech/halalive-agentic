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

/**
 * 带稳定数值编码的枚举。
 *
 * <p>编码只增不改：已发布的 code 永不重排、永不复用。AI / 提示词只认 {@code name()}，
 * 内存、Redis、数据库只认 {@code code()}；两者之间只允许经本接口与 {@link MemoryCodes} 转换。</p>
 *
 * @author devon
 */
public interface MemoryCode {

    /** 持久化编码（内存 / Redis / MySQL 用）。 */
    int code();

    /** 对外名称（AI 交互、日志、后台展示用）。 */
    default String label() {
        return ((Enum<?>) this).name();
    }

    /** 按编码查枚举；未知编码抛 {@link IllegalArgumentException}，绝不返回 null。 */
    static <E extends Enum<E> & MemoryCode> E of(Class<E> type, int code) {
        return MemoryCodes.of(type, code);
    }
}
