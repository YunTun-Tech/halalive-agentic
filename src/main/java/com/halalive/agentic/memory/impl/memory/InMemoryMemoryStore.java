/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.memory;

import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryStore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * L3 存储的内存实现：单机、无事务、进程退出即丢。
 *
 * <p>用途：单元测试、本地联调、框架默认装配（生产替换成 MyBatis 实现，行为契约相同）。</p>
 *
 * @author devon
 */
public final class InMemoryMemoryStore implements MemoryStore {

    private final Map<Long, MemoryRecord> rows = new ConcurrentHashMap<>();
    private final AtomicLong seq = new AtomicLong(1000);

    @Override
    public Optional<MemoryRecord> findById(long id) {
        return Optional.ofNullable(rows.get(id));
    }

    @Override
    public List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit) {
        boolean allScopes = path == null || path.depth() == 0;   // 根路径 = 全量（后台检索）
        List<String> ancestors = allScopes ? List.of() : path.ancestors();
        List<MemoryRecord> out = new ArrayList<>();
        for (MemoryRecord r : rows.values()) {
            if (r.status() != MemoryStatus.ACTIVE) {
                continue;
            }
            if (!allScopes && !ancestors.contains(r.scopePath())) {
                continue;
            }
            if (meanings != null && !meanings.isEmpty() && !meanings.contains((int) r.meaningCode())) {
                continue;
            }
            out.add(r);
        }
        out.sort(Comparator
                .comparingInt((MemoryRecord r) -> -depth(r.scopePath()))
                .thenComparing(Comparator.comparingInt((MemoryRecord r) -> -r.importanceK()))
                .thenComparing(Comparator.comparingLong(MemoryRecord::updatedAt).reversed()));
        int n = limit <= 0 ? out.size() : Math.min(limit, out.size());
        return new ArrayList<>(out.subList(0, n));
    }

    @Override
    public long insert(MemoryRecord record) {
        long id = record.id() > 0 ? record.id() : seq.incrementAndGet();
        long now = System.currentTimeMillis();
        MemoryRecord stored = record.toBuilder().id(id).createdAt(now).updatedAt(now).build();
        rows.put(id, stored);
        return id;
    }

    @Override
    public boolean update(MemoryRecord record, int expectedVersion) {
        MemoryRecord current = rows.get(record.id());
        if (current == null || current.version() != expectedVersion) {
            return false;
        }
        rows.put(record.id(), record.toBuilder().updatedAt(System.currentTimeMillis()).build());
        return true;
    }

    @Override
    public int touch(Collection<Long> ids, long at) {
        int n = 0;
        for (Long id : ids) {
            MemoryRecord r = rows.get(id);
            if (r != null) {
                rows.put(id, r.toBuilder().hitCount(r.hitCount() + 1).updatedAt(at).build());
                n++;
            }
        }
        return n;
    }

    @Override
    public int updateStatus(long id, MemoryStatus status, long at, String actor, String reason) {
        MemoryRecord r = rows.get(id);
        if (r == null) {
            return 0;
        }
        rows.put(id, r.toBuilder().status(status).updatedAt(at).build());
        return 1;
    }

    /** 测试/运维用：当前全部行（含非 ACTIVE），按 id 升序。 */
    public List<MemoryRecord> all() {
        List<MemoryRecord> list = new ArrayList<>(rows.values());
        list.sort(Comparator.comparingLong(MemoryRecord::id));
        return list;
    }

    public int size() {
        return rows.size();
    }

    public void clear() {
        rows.clear();
    }

    private int depth(String scopePath) {
        if (scopePath == null || "/".equals(scopePath)) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < scopePath.length(); i++) {
            if (scopePath.charAt(i) == '/') {
                n++;
            }
        }
        return n;
    }
}
