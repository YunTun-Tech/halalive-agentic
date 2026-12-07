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

/**
 * 情景记忆的一条消息（会话热窗口用）。
 *
 * @author devon
 */
public final class MemoryTurn {

    public enum Role { USER, ASSISTANT, TOOL }

    private final Role role;
    private final String text;
    private final long at;

    public MemoryTurn(Role role, String text, long at) {
        this.role = role;
        this.text = text;
        this.at = at;
    }

    public Role role() {
        return role;
    }

    public String text() {
        return text;
    }

    public long at() {
        return at;
    }
}
