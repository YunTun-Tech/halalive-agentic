/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.memory.vector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Qdrant REST 适配器：每个空间一个 collection（{@code <prefix>_<space>}），物理隔离。
 *
 * <p>用到的四个端点：</p>
 * <pre>
 * PUT  /collections/{c}                     建集合（幂等，已存在返回 409 视为成功）
 * PUT  /collections/{c}/points?wait=false   写入（同 id 覆盖）
 * POST /collections/{c}/points/delete       删除
 * POST /collections/{c}/points/search       近邻检索
 * POST /collections/{c}/points/count        点数
 * </pre>
 *
 * <p>点 id 由 ref 派生（{@link UUID#nameUUIDFromBytes}），同一记忆重复写入不会产生重复点；
 * payload 里仍带业务 id，检索后回表用。</p>
 *
 * <p>失败策略：抛 RuntimeException，由上层超时/降级兜住——记忆读写不依赖向量库可用。</p>
 *
 * @author devon
 */
public final class QdrantVectorStore implements VectorStore {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final String apiKey;
    private final String collectionPrefix;
    private final int dimension;
    private final HttpClient client;
    private final Duration timeout;
    private final java.util.Set<String> ensured = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public QdrantVectorStore(String baseUrl, String apiKey, int dimension) {
        this(baseUrl, apiKey, "mem", dimension, Duration.ofSeconds(3));
    }

    public QdrantVectorStore(String baseUrl, String apiKey, String collectionPrefix,
                             int dimension, Duration timeout) {
        this.baseUrl = (baseUrl == null ? "" : baseUrl).replaceAll("/+$", "");
        this.apiKey = apiKey;
        this.collectionPrefix = collectionPrefix;
        this.dimension = dimension;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    @Override
    public void upsert(String space, String ref, float[] vector, Map<String, Object> payload) {
        ensureCollection(space);
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("id", pointId(ref));
        point.put("vector", toList(vector));
        point.put("payload", payload == null ? Map.of() : payload);
        call("PUT", "/collections/" + collection(space) + "/points?wait=false",
                write(Map.of("points", List.of(point))));
    }

    @Override
    public void delete(String space, String ref) {
        call("POST", "/collections/" + collection(space) + "/points/delete?wait=false",
                write(Map.of("points", List.of(pointId(ref)))));
    }

    @Override
    public List<Hit> search(String space, float[] vector, int k) {
        String body = write(Map.of(
                "vector", toList(vector),
                "limit", Math.max(1, k),
                "with_payload", true));
        JsonNode root = call("POST", "/collections/" + collection(space) + "/points/search", body);
        List<Hit> hits = new ArrayList<>();
        for (JsonNode item : root.path("result")) {
            JsonNode payload = item.path("payload");
            Map<String, Object> map = new LinkedHashMap<>();
            payload.fields().forEachRemaining(e -> map.put(e.getKey(), toJava(e.getValue())));
            hits.add(new Hit(item.path("id").asText(), item.path("score").asDouble(), map));
        }
        return hits;
    }

    @Override
    public long count(String space) {
        JsonNode root = call("POST", "/collections/" + collection(space) + "/points/count",
                write(Map.of("exact", true)));
        return root.path("result").path("count").asLong();
    }

    @Override
    public void health() {
        call("GET", "/collections", null);
    }

    /** 建集合；已存在（409）直接忽略。 */
    public void ensureCollection(String space) {
        if (ensured.contains(space)) {
            return;
        }
        String body = write(Map.of("vectors", Map.of("size", dimension, "distance", "Cosine")));
        try {
            call("PUT", "/collections/" + collection(space), body);
            ensured.add(space);
        } catch (RuntimeException e) {
            String msg = String.valueOf(e.getMessage());
            if (!msg.contains("409") && !msg.toLowerCase().contains("already exists")) {
                throw e;
            }
            ensured.add(space);
        }
    }

    public String collection(String space) {
        return collectionPrefix + "_" + space;
    }

    public static String pointId(String ref) {
        return UUID.nameUUIDFromBytes(ref.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private JsonNode call(String method, String path, String jsonBody) {
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(timeout);
            if (apiKey != null && !apiKey.isBlank()) {
                rb.header("api-key", apiKey);
            }
            if (jsonBody == null) {
                rb.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                rb.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
            }
            HttpResponse<String> resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) {
                throw new IllegalStateException("qdrant " + method + " " + path
                        + " -> " + resp.statusCode() + ": " + resp.body());
            }
            return resp.body() == null || resp.body().isBlank()
                    ? MAPPER.createObjectNode()
                    : MAPPER.readTree(resp.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("qdrant interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("qdrant call failed: " + method + " " + path, e);
        }
    }

    private String write(Object body) {
        try {
            return MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Float> toList(float[] v) {
        List<Float> out = new ArrayList<>(v.length);
        for (float f : v) {
            out.add(f);
        }
        return out;
    }

    private Object toJava(JsonNode node) {
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isFloatingPointNumber()) {
            return node.asDouble();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        return node.toString();
    }
}
