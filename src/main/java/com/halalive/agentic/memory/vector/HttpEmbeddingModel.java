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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI 兼容 /v1/embeddings 客户端（OpenAI、Azure、通义、vLLM、Ollama 的 OpenAI 端点都能用）。
 *
 * <p>配置项：baseUrl、apiKey、model、dimension。dimension 必须与模型真实维度一致，
 * 否则向量库会因维度不符拒写。</p>
 *
 * <p>失败策略：抛 {@link IllegalStateException}，由上层（{@code DefaultMemoryManager} 的
 * 异步超时/降级）兜住——向量化失败不能阻断对话，只是这一轮没有语义检索。</p>
 *
 * @author devon
 */
public final class HttpEmbeddingModel implements EmbeddingModel {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final int dimension;
    private final HttpClient client;
    private final Duration timeout;

    public HttpEmbeddingModel(String baseUrl, String apiKey, String model, int dimension) {
        this(baseUrl, apiKey, model, dimension, Duration.ofSeconds(5));
    }

    public HttpEmbeddingModel(String baseUrl, String apiKey, String model, int dimension, Duration timeout) {
        String b = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.endpoint = b.endsWith("/embeddings") ? b : b + "/embeddings";
        this.apiKey = apiKey;
        this.model = model;
        this.dimension = dimension;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    }

    @Override
    public float[] embed(String text) {
        return embedBatch(List.of(text == null ? "" : text)).get(0);
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        try {
            String body = MAPPER.writeValueAsString(java.util.Map.of("model", model, "input", texts));
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));
            if (apiKey != null && !apiKey.isBlank()) {
                rb.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) {
                throw new IllegalStateException("embedding http " + resp.statusCode() + ": " + resp.body());
            }
            JsonNode data = MAPPER.readTree(resp.body()).path("data");
            List<float[]> out = new ArrayList<>(texts.size());
            for (JsonNode item : data) {
                JsonNode arr = item.path("embedding");
                float[] v = new float[arr.size()];
                for (int i = 0; i < arr.size(); i++) {
                    v[i] = (float) arr.get(i).asDouble();
                }
                if (v.length != dimension) {
                    throw new IllegalStateException("dimension mismatch: expected " + dimension + ", got " + v.length);
                }
                out.add(v);
            }
            if (out.size() != texts.size()) {
                throw new IllegalStateException("embedding count mismatch: " + out.size() + "/" + texts.size());
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("embedding interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("embedding failed: " + endpoint, e);
        }
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public String modelId() {
        return model + "@" + dimension;
    }
}
