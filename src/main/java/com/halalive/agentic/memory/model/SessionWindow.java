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

import java.util.ArrayList;
import java.util.List;

/**
 * 会话热窗口：最近 N 轮原文 + 更早轮次摘要（Redis L1）。
 *
 * @author devon
 */
public final class SessionWindow {

    private final List<MemoryTurn> turns;
    private final String summary;
    private final long updatedAt;
    private final boolean coldRebuilt;

    public SessionWindow(List<MemoryTurn> turns, String summary, long updatedAt, boolean coldRebuilt) {
        this.turns = turns == null ? List.of() : List.copyOf(turns);
        this.summary = summary;
        this.updatedAt = updatedAt;
        this.coldRebuilt = coldRebuilt;
    }

    public static SessionWindow empty() {
        return new SessionWindow(List.of(), null, 0L, false);
    }

    public SessionWindow withTurn(MemoryTurn turn, int maxTurns) {
        List<MemoryTurn> next = new ArrayList<>(turns);
        next.add(turn);
        if (next.size() > maxTurns * 2) {
            next = new ArrayList<>(next.subList(next.size() - maxTurns * 2, next.size()));
        }
        return new SessionWindow(next, summary, turn.at(), coldRebuilt);
    }

    public List<MemoryTurn> turns() {
        return turns;
    }

    public String summary() {
        return summary;
    }

    public long updatedAt() {
        return updatedAt;
    }

    public boolean coldRebuilt() {
        return coldRebuilt;
    }

    public boolean isEmpty() {
        return turns.isEmpty() && (summary == null || summary.isBlank());
    }
}
