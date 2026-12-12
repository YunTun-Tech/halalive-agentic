/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.fasterxml.jackson.core.type.TypeReference
 *  com.fasterxml.jackson.databind.ObjectMapper
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.beans.factory.annotation.Autowired
 *  org.springframework.beans.factory.annotation.Value
 *  org.springframework.boot.web.client.RestTemplateBuilder
 *  org.springframework.http.HttpEntity
 *  org.springframework.http.HttpHeaders
 *  org.springframework.stereotype.Component
 *  org.springframework.util.MultiValueMap
 *  org.springframework.web.client.HttpStatusCodeException
 *  org.springframework.web.client.RestTemplate
 */
package com.halalive.agentic.web.provider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.web.api.PageReader;
import com.halalive.agentic.web.api.SecretSource;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.api.WebSearchProvider;
import com.halalive.agentic.web.service.DeepSeekRateLimiter;
import com.halalive.agentic.web.service.FetchStats;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

@Component
public class DeepSeekSearchClient
implements WebSearchProvider,
PageReader {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(DeepSeekSearchClient.class);
    private static final String LOG_TAG = "[DEEPSEEK-SEARCH]";
    private final RestTemplate rest;
    private final ObjectMapper objectMapper;
    private final SecretSource secretSource;
    private final String baseUrl;
    private final String configuredKey;
    private final DeepSeekRateLimiter limiter;

    @Autowired
    public DeepSeekSearchClient(RestTemplateBuilder builder, ObjectMapper objectMapper, SecretSource secretSource, @Value(value="${deepseek.base-url:${agentic.deepseek.base-url:https://api.deepseek.com}}") String baseUrl, @Value(value="${deepseek.api-key:${agentic.deepseek.api-key:}}") String configuredKey, @Value(value="${agentic.deepseek.search-qps:90}") double searchQps, @Value(value="${agentic.deepseek.fetch-qps:20}") double fetchQps, @Value(value="${agentic.deepseek.fetch-domain-qps:3}") double domainQps) {
        this.rest = builder.setConnectTimeout(Duration.ofSeconds(5L)).setReadTimeout(Duration.ofSeconds(45L)).build();
        this.objectMapper = objectMapper;
        this.secretSource = secretSource;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.configuredKey = configuredKey;
        this.limiter = new DeepSeekRateLimiter(searchQps, fetchQps, domainQps);
        log.info("[DEEPSEEK-SEARCH] baseUrl={} keyConfigured={} limits={}", new Object[]{this.baseUrl, !this.apiKey().isEmpty(), this.limiter.describe()});
    }

    public DeepSeekSearchClient(RestTemplateBuilder builder, ObjectMapper objectMapper, SecretSource secretSource, String baseUrl, String configuredKey) {
        this(builder, objectMapper, secretSource, baseUrl, configuredKey, 90.0, 20.0, 3.0);
    }

    @Override
    public boolean ready() {
        return !this.apiKey().isEmpty();
    }

    @Override
    public String name() {
        return "deepseek";
    }

    @Override
    public String missingHint() {
        return "\u7f51\u9875\u641c\u7d22\u672a\u914d\u7f6e\uff1a\u7cfb\u7edf\u914d\u7f6e\u52a0 search.serper.api-key\uff08\u63a8\u8350\uff0c\u771f Google \u7ed3\u679c\uff09\u6216 deepseek.api-key\uff1b\u4e5f\u53ef\u8bbe\u7f6e\u73af\u5883\u53d8\u91cf SERPER_API_KEY / DEEPSEEK_API_KEY";
    }

    @Override
    public List<Map<String, Object>> search(String query, Integer count, Boolean needContent, String oriQuestion) {
        this.requireKey();
        this.limiter.acquireSearch();
        LinkedHashMap<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("query", query);
        body.put("count", count == null ? 10 : Math.max(1, Math.min(50, count)));
        body.put("need_content", needContent != null && needContent != false);
        if (oriQuestion != null && !oriQuestion.trim().isEmpty()) {
            String oq = oriQuestion.trim();
            // DeepSeek /v1/tools/search 要求 ori_question 1-128 字符，超长直接 400
            if (oq.length() > 128) {
                log.warn("[DEEPSEEK-SEARCH] ori_question truncated {} -> 128 chars: {}", oq.length(),
                        oq.substring(0, 64));
                oq = oq.substring(0, 128);
            }
            body.put("ori_question", oq);
        }
        Map<String, Object> resp = this.post("/v1/tools/search", body);
        Object results = resp.get("results");
        ArrayList<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        if (results instanceof List) {
            List list = (List)results;
            for (Object o : list) {
                if (!(o instanceof Map)) continue;
                Map m = (Map)o;
                LinkedHashMap row = new LinkedHashMap();
                row.put("title", m.get("title"));
                row.put("url", m.get("url"));
                row.put("snippet", m.get("snippet"));
                row.put("summary", m.get("summary"));
                row.put("content", m.get("content"));
                row.put("siteName", m.get("site_name"));
                row.put("date", m.get("date"));
                row.put("authority", m.get("authority"));
                row.put("rerankScore", m.get("rerank_score"));
                out.add(row);
            }
        }
        return out;
    }

    public Map<String, Object> fetch(String url) {
        this.requireKey();
        this.limiter.acquireFetch(url);
        long start = System.currentTimeMillis();
        try {
            LinkedHashMap<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("url", url);
            Map<String, Object> resp = this.post("/v1/tools/fetch", body);
            Object c = resp.getOrDefault("content", "");
            boolean empty = c == null || String.valueOf(c).isBlank();
            FetchStats.record(FetchStats.DEEPSEEK_FETCH, !empty, empty, System.currentTimeMillis() - start);
            LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("title", resp.getOrDefault("title", ""));
            out.put("content", resp.getOrDefault("content", ""));
            return out;
        } catch (RuntimeException e) {
            FetchStats.record(FetchStats.DEEPSEEK_FETCH, false, false, System.currentTimeMillis() - start);
            throw e;
        }
    }

    @Override
    public Map<String, Object> read(String url) {
        return this.fetch(url);
    }

    /*
     * Loose catch block
     */
    private Map<String, Object> post(String path, Map<String, Object> body) {
        String json;
        try {
            json = this.objectMapper.writeValueAsString(body);
        }
        catch (Exception e) {
            throw new IllegalStateException("\u8bf7\u6c42\u4f53\u5e8f\u5217\u5316\u5931\u8d25: " + e.getMessage(), e);
        }
        log.debug("[DEEPSEEK-SEARCH] request {} {}: {}", new Object[]{path, this.baseUrl + path, json});
        int attempt = 0;
        while (true) {
            try {
                String raw = (String)this.rest.postForObject(this.baseUrl + path, (Object)new HttpEntity((Object)json, (MultiValueMap)this.headers()), String.class, new Object[0]);
                log.debug("[DEEPSEEK-SEARCH] response {} ({} bytes): {}", new Object[]{path, raw == null ? 0 : raw.length(), raw == null ? "" : (raw.length() > 4000 ? raw.substring(0, 4000) + "..." : raw)});
                return (Map)this.objectMapper.readValue(raw, (TypeReference)new TypeReference<Map<String, Object>>(){});
            }
            catch (HttpStatusCodeException e) {
                boolean retryable;
                int code = e.getStatusCode().value();
                boolean bl = retryable = code == 408 || code == 429 || code >= 500;
                if (!retryable || attempt >= 2) {
                    throw new DeepSeekSearchException(code, DeepSeekSearchClient.errorMessage(e), retryable);
                }
                DeepSeekSearchClient.sleep(code == 429 ? (long)(attempt == 1 ? 2000 : 5000) : (long)(++attempt == 1 ? 600 : 1500));
                continue;
            }
            catch (WebSearchException e) {
                throw e;
            }
            catch (Exception e) {
                throw new IllegalStateException("\u8c03\u7528 DeepSeek " + path + " \u5931\u8d25: " + e.getMessage(), e);
            }
        }
    }

    private HttpHeaders headers() {
        HttpHeaders h = new HttpHeaders();
        h.set("Authorization", "Bearer " + this.apiKey());
        h.set("Content-Type", "application/json");
        return h;
    }

    private String apiKey() {
        try {
            Optional<String> fromDb = this.secretSource.get("deepseek.api-key");
            if (fromDb.isPresent() && !fromDb.get().trim().isEmpty()) {
                return fromDb.get().trim();
            }
        }
        catch (Exception fromDb) {
            // empty catch block
        }
        String env = System.getenv("DEEPSEEK_API_KEY");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        return this.configuredKey == null ? "" : this.configuredKey.trim();
    }

    private void requireKey() {
        if (this.apiKey().isEmpty()) {
            throw new IllegalStateException("\u672a\u914d\u7f6e DeepSeek API Key\uff1a\u8bf7\u5728\u7cfb\u7edf\u914d\u7f6e\u91cc\u52a0 deepseek.api-key\uff0c\u6216\u8bbe\u7f6e\u73af\u5883\u53d8\u91cf DEEPSEEK_API_KEY\uff08\u7f51\u9875\u641c\u7d22/\u6293\u53d6\u90fd\u9700\u8981\uff09");
        }
    }

    private static String errorMessage(HttpStatusCodeException e) {
        String body = e.getResponseBodyAsString();
        if (body == null || body.isEmpty()) {
            return e.getStatusText();
        }
        try {
            Map em;
            Map m = (Map)new ObjectMapper().readValue(body, (TypeReference)new TypeReference<Map<String, Object>>(){});
            Object err = m.get("error");
            if (err instanceof Map && (em = (Map)err).get("message") != null) {
                return String.valueOf(em.get("message"));
            }
        }
        catch (Exception exception) {
            // empty catch block
        }
        return body.length() > 200 ? body.substring(0, 200) : body;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        }
        catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    public static class DeepSeekSearchException
    extends WebSearchException {
        public DeepSeekSearchException(int status, String message, boolean retryable) {
            super(status, message, retryable);
        }
    }
}

