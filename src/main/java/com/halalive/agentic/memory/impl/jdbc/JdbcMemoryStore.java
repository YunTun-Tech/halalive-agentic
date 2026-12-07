/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.jdbc;

import com.halalive.agentic.memory.enums.MemoryCodes;
import com.halalive.agentic.memory.enums.MemoryLifecycleType;
import com.halalive.agentic.memory.enums.MemoryLoadPolicy;
import com.halalive.agentic.memory.enums.MemoryScopeType;
import com.halalive.agentic.memory.enums.MemorySemanticType;
import com.halalive.agentic.memory.enums.MemorySourceType;
import com.halalive.agentic.memory.enums.MemoryStatus;
import com.halalive.agentic.memory.enums.MemoryStorageType;
import com.halalive.agentic.memory.model.MemoryRecord;
import com.halalive.agentic.memory.model.ScopePath;
import com.halalive.agentic.memory.spi.MemoryStore;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * L3 的 JDBC 实现（MySQL / H2-MySQL 模式通用，不依赖 MyBatis）。
 *
 * <p>契约要点：</p>
 * <ul>
 *   <li>只存 code，不存枚举名；读写都过 {@link MemoryCodes}</li>
 *   <li>唯一性由 (space_code, scope_path, memory_key, meaning_code, version) 保证，历史版本保留</li>
 *   <li>update 用 version 做乐观锁；touch 只加命中数</li>
 *   <li>find 只返回 ACTIVE，且 scope_path 走 IN（前缀祖先）</li>
 * </ul>
 *
 * @author devon
 */
public final class JdbcMemoryStore implements MemoryStore {

    private static final String COLUMNS = "id, space_code, tenant_id, scope_code, scope_ref_id, scope_path, "
            + "meaning_code, lifecycle_code, storage_code, load_policy, source_code, "
            + "confidence_k, importance_k, status_code, version, valid_from, valid_to, "
            + "memory_key, value_text, lang, evidence, created_at, updated_at, hit_count";

    private final DataSource dataSource;

    public JdbcMemoryStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Optional<MemoryRecord> findById(long id) {
        String sql = "SELECT " + COLUMNS + " FROM tb_agent_memory WHERE id = ?";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("findById failed: " + id, e);
        }
    }

    @Override
    public List<MemoryRecord> find(ScopePath path, Collection<Integer> meanings, int limit) {
        List<String> ancestors = path == null || path.depth() == 0
                ? List.of() : path.ancestors();
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM tb_agent_memory WHERE status_code = ?");
        boolean filterScope = !ancestors.isEmpty();
        if (filterScope) {
            sql.append(" AND scope_path IN (").append(String.join(",", Collections.nCopies(ancestors.size(), "?"))).append(")");
        }
        if (meanings != null && !meanings.isEmpty()) {
            sql.append(" AND meaning_code IN (").append(String.join(",", Collections.nCopies(meanings.size(), "?"))).append(")");
        }
        sql.append(" ORDER BY scope_path DESC, importance_k DESC, updated_at DESC");
        int n = limit <= 0 ? 200 : limit;
        sql.append(" LIMIT ").append(n);

        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i = 1;
            ps.setInt(i++, MemoryStatus.ACTIVE.code());
            if (filterScope) {
                for (String a : ancestors) {
                    ps.setString(i++, a);
                }
            }
            if (meanings != null && !meanings.isEmpty()) {
                for (Integer m : meanings) {
                    ps.setInt(i++, m);
                }
            }
            List<MemoryRecord> out = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(map(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("find failed", e);
        }
    }

    @Override
    public long insert(MemoryRecord r) {
        long id = r.id() > 0 ? r.id() : nextId();
        long now = System.currentTimeMillis();
        String sql = "INSERT INTO tb_agent_memory (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.setString(2, r.space());
            ps.setLong(3, r.tenantId());
            ps.setInt(4, r.scopeCode());
            ps.setLong(5, r.scopeRefId());
            ps.setString(6, r.scopePath());
            ps.setInt(7, r.meaningCode());
            ps.setInt(8, r.lifecycleCode());
            ps.setInt(9, r.storageCode());
            ps.setInt(10, r.loadPolicyCode());
            ps.setInt(11, r.sourceCode());
            ps.setInt(12, r.confidenceK());
            ps.setInt(13, r.importanceK());
            ps.setInt(14, r.statusCode());
            ps.setInt(15, r.version());
            ps.setLong(16, r.validFrom());
            ps.setLong(17, r.validTo());
            ps.setString(18, r.key());
            ps.setString(19, r.value());
            ps.setString(20, r.lang());
            ps.setString(21, r.evidence());
            ps.setLong(22, r.createdAt() > 0 ? r.createdAt() : now);
            ps.setLong(23, r.updatedAt() > 0 ? r.updatedAt() : now);
            ps.setInt(24, r.hitCount());
            ps.executeUpdate();
            return id;
        } catch (SQLException e) {
            throw new IllegalStateException("insert failed: " + r.key(), e);
        }
    }

    @Override
    public boolean update(MemoryRecord r, int expectedVersion) {
        String sql = "UPDATE tb_agent_memory SET value_text=?, confidence_k=?, importance_k=?, status_code=?, "
                + "valid_from=?, valid_to=?, updated_at=?, version=? "
                + "WHERE id=? AND version=?";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, r.value());
            ps.setInt(2, r.confidenceK());
            ps.setInt(3, r.importanceK());
            ps.setInt(4, r.statusCode());
            ps.setLong(5, r.validFrom());
            ps.setLong(6, r.validTo());
            ps.setLong(7, System.currentTimeMillis());
            ps.setInt(8, r.version());
            ps.setLong(9, r.id());
            ps.setInt(10, expectedVersion);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("update failed: " + r.id(), e);
        }
    }

    @Override
    public int touch(Collection<Long> ids, long at) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        String sql = "UPDATE tb_agent_memory SET hit_count = hit_count + 1, updated_at = ? WHERE id = ?";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            c.setAutoCommit(false);
            try {
                for (Long id : ids) {
                    ps.setLong(1, at);
                    ps.setLong(2, id);
                    ps.addBatch();
                }
                int[] rows = ps.executeBatch();
                c.commit();
                int n = 0;
                for (int r : rows) {
                    n += Math.max(r, 0);
                }
                return n;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("touch failed", e);
        }
    }

    @Override
    public int updateStatus(long id, MemoryStatus status, long at, String actor, String reason) {
        String sql = "UPDATE tb_agent_memory SET status_code=?, updated_at=? WHERE id=?";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, status.code());
            ps.setLong(2, at);
            ps.setLong(3, id);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("updateStatus failed: " + id, e);
        }
    }

    private long nextId() {
        return java.util.concurrent.ThreadLocalRandom.current().nextLong(1_000_000L, Long.MAX_VALUE >> 8);
    }

    private MemoryRecord map(ResultSet rs) throws SQLException {
        return MemoryRecord.builder()
                .id(rs.getLong("id"))
                .space(rs.getString("space_code"))
                .tenantId(rs.getLong("tenant_id"))
                .scope(MemoryCodes.of(MemoryScopeType.class, rs.getInt("scope_code")))
                .scopeRefId(rs.getLong("scope_ref_id"))
                .scopePath(ScopePath.of(rs.getString("scope_path")))
                .meaning(MemoryCodes.of(MemorySemanticType.class, rs.getInt("meaning_code")))
                .lifecycle(MemoryCodes.of(MemoryLifecycleType.class, rs.getInt("lifecycle_code")))
                .storage(MemoryCodes.of(MemoryStorageType.class, rs.getInt("storage_code")))
                .loadPolicy(MemoryCodes.of(MemoryLoadPolicy.class, rs.getInt("load_policy")))
                .source(MemoryCodes.of(MemorySourceType.class, rs.getInt("source_code")))
                .confidenceK(rs.getInt("confidence_k"))
                .importanceK(rs.getInt("importance_k"))
                .status(MemoryCodes.of(MemoryStatus.class, rs.getInt("status_code")))
                .version(rs.getInt("version"))
                .validFrom(rs.getLong("valid_from"))
                .validTo(rs.getLong("valid_to"))
                .key(rs.getString("memory_key"))
                .value(rs.getString("value_text"))
                .lang(rs.getString("lang"))
                .evidence(rs.getString("evidence"))
                .createdAt(rs.getLong("created_at"))
                .updatedAt(rs.getLong("updated_at"))
                .hitCount(rs.getInt("hit_count"))
                .build();
    }
}
