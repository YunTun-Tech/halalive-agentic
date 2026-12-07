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
 * 记忆生命周期状态（七态）。只有 ACTIVE 参与检索。
 *
 * <pre>
 * CREATED → VALIDATING → ACTIVE → UPDATED / EXPIRED / REVOKED
 *                                   └→ ARCHIVED → DELETED
 * </pre>
 *
 * @author devon
 */
public enum MemoryStatus implements MemoryCode {

    /** 新建：刚产生，尚未校验，不参与检索。 */
    CREATED(1, "新建（待校验）"),

    /** 校验中：核对来源、证据、可信度，不参与检索。 */
    VALIDATING(2, "校验中"),

    /** 生效：可参与检索与注入。唯一可检索状态。 */
    ACTIVE(3, "生效"),

    /** 已更新：被新版本替代，保留历史，不参与检索。 */
    UPDATED(4, "已更新（被新版本替代）"),

    /** 已过期：有效期结束，不参与检索。 */
    EXPIRED(5, "已过期"),

    /** 已归档：只读留存，可查不可用。 */
    ARCHIVED(6, "已归档"),

    /** 已删除：软删并清理索引（L4/L5 同步删除）。 */
    DELETED(7, "已删除");

    private final int code;
    private final String cn;

    MemoryStatus(int code, String cn) {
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

    public boolean searchable() {
        return this == ACTIVE;
    }
}
