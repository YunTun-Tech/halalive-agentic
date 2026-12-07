/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.trace;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 内存轨迹（环形缓冲）：本地联调与单测用，进程退出即丢。
 *
 * @author devon
 */
public final class InMemoryTraceRecorder implements TraceRecorder {

    private final int capacity;
    private final Deque<AgentTrace> traces = new ArrayDeque<>();

    public InMemoryTraceRecorder() {
        this(500);
    }

    public InMemoryTraceRecorder(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    @Override
    public void record(AgentTrace trace) {
        if (trace == null) {
            return;
        }
        synchronized (traces) {
            traces.addLast(trace);
            while (traces.size() > capacity) {
                traces.removeFirst();
            }
        }
    }

    public List<AgentTrace> all() {
        synchronized (traces) {
            return new ArrayList<>(traces);
        }
    }

    public List<AgentTrace> byAgent(String agentId) {
        return all().stream().filter(t -> t.agentId().equals(agentId)).toList();
    }

    public int size() {
        synchronized (traces) {
            return traces.size();
        }
    }

    public void clear() {
        synchronized (traces) {
            traces.clear();
        }
    }
}
