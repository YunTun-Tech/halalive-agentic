/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.blueprint;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 蓝图注册表：按 id 找智能体配置，支持热重载。
 *
 * <p>应用启动时 {@link #reload(BlueprintSource)} 拉一次，配置变更后再拉一次即可；
 * 运行中的 BusinessAgent 持有旧蓝图不受影响（重建才会生效），便于灰度。</p>
 *
 * @author devon
 */
public final class BlueprintRegistry {

    private final Map<String, AgentBlueprint> blueprints = new ConcurrentHashMap<>();

    public static BlueprintRegistry empty() {
        return new BlueprintRegistry();
    }

    public BlueprintRegistry register(AgentBlueprint blueprint) {
        if (blueprint == null || blueprint.id() == null || blueprint.id().isBlank()) {
            throw new IllegalArgumentException("blueprint id is required");
        }
        blueprints.put(blueprint.id(), blueprint);
        return this;
    }

    public Optional<AgentBlueprint> find(String id) {
        return Optional.ofNullable(id == null ? null : blueprints.get(id));
    }

    /** 取不到就抛：调用方明确知道该智能体必须存在。 */
    public AgentBlueprint require(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("blueprint not found: " + id));
    }

    public List<AgentBlueprint> list() {
        return blueprints.values().stream()
                .sorted(java.util.Comparator.comparing(AgentBlueprint::id))
                .toList();
    }

    public int size() {
        return blueprints.size();
    }

    /** 全量重载：解析失败抛异常，旧配置保留（不清空）。 */
    public int reload(BlueprintSource source) {
        Collection<AgentBlueprint> parsed = BlueprintConfig.fromAll(source.load());
        blueprints.clear();
        parsed.forEach(this::register);
        return blueprints.size();
    }

    public void clear() {
        blueprints.clear();
    }
}
