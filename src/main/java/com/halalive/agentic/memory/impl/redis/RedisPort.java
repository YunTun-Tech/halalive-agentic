/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.impl.redis;

import java.time.Duration;
import java.util.Map;

/**
 * Redis 最小操作面：框架只依赖这几个方法，具体实现交给业务侧的 client（Spring Data / Jedis / Lettuce）。
 *
 * <p>之所以不直接依赖 Spring Data Redis：框架要能被非 Spring 场景复用，
 * 且升级客户端不该牵动记忆逻辑。</p>
 *
 * @author devon
 */
public interface RedisPort {

    /** 读整个 HASH；不存在返回空 Map。 */
    Map<String, String> hgetAll(String key);

    /** 写字段并设置 TTL（一次 HSET + 一次 EXPIRE，实现可合并）。 */
    void hsetAll(String key, Map<String, String> fields, Duration ttl);

    String get(String key);

    void set(String key, String value, Duration ttl);

    void delete(String key);

    /** SET NX PX：返回 true 表示抢到锁。 */
    boolean setIfAbsent(String key, String value, Duration ttl);

    /** 续期；不存在返回 false。 */
    boolean expire(String key, Duration ttl);
}
