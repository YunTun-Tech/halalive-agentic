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
 * 记忆生命周期（Dimension 3）。code 只增不改。
 *
 * @author devon
 */
public enum MemoryLifecycleType implements MemoryCode {

    EPHEMERAL(1, "瞬时"),
    SHORT_TERM(2, "短期"),
    MEDIUM_TERM(3, "中期"),
    LONG_TERM(4, "长期"),
    PERSISTENT(5, "持续约束");

    private final int code;
    private final String cn;

    MemoryLifecycleType(int code, String cn) {
        this.code = code;
        this.cn = cn;
    }

    @Override
    public int code() {
        return code;
    }

    public String cn() {
        return cn;
    }

    /** PERSISTENT 不允许 TTL 过期，只能 revoke。 */
    public boolean expirable() {
        return this != PERSISTENT;
    }
}
