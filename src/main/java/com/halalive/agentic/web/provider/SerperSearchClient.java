/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.fasterxml.jackson.core.type.TypeReference
 *  com.fasterxml.jackson.databind.ObjectMapper
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.beans.factory.annotation.Value
 *  org.springframework.boot.web.client.RestTemplateBuilder
 *  org.springframework.http.HttpEntity
 *  org.springframework.http.HttpHeaders
 *  org.springframework.http.MediaType
 *  org.springframework.stereotype.Component
 *  org.springframework.util.MultiValueMap
 *  org.springframework.web.client.HttpStatusCodeException
 *  org.springframework.web.client.RestTemplate
 */
package com.halalive.agentic.web.provider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.halalive.agentic.web.api.SecretSource;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.api.WebSearchProvider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

@Component
public class SerperSearchClient
implements WebSearchProvider {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(SerperSearchClient.class);
    private static final String LOG_TAG = "[SERPER]";
    private static final String KEY_DB = "search.serper.api-key";
    private final RestTemplate rest;
    private final ObjectMapper objectMapper;
    private final SecretSource secretSource;
    private final String baseUrl;
    private final String configuredKey;

    public SerperSearchClient(RestTemplateBuilder builder, ObjectMapper objectMapper, SecretSource secretSource, @Value(value="${agentic.search.serper.base-url:https://google.serper.dev}") String baseUrl, @Value(value="${agentic.search.serper.api-key:}") String configuredKey) {
        this.rest = builder.setConnectTimeout(Duration.ofSeconds(5L)).setReadTimeout(Duration.ofSeconds(30L)).build();
        this.objectMapper = objectMapper;
        this.secretSource = secretSource;
        String b = baseUrl == null ? "" : baseUrl.trim();
        this.baseUrl = b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
        this.configuredKey = configuredKey;
        log.info("[SERPER] baseUrl={} keyConfigured={}", (Object)this.baseUrl, (Object)(!this.apiKey().isEmpty() ? 1 : 0));
    }

    @Override
    public String name() {
        return "serper";
    }

    @Override
    public boolean ready() {
        return !this.apiKey().isEmpty();
    }

    @Override
    public String missingHint() {
        return "\u7f51\u9875\u641c\u7d22\u672a\u914d\u7f6e\uff1a\u7cfb\u7edf\u914d\u7f6e\u52a0 search.serper.api-key\uff08Serper Key\uff09\uff0c\u6216\u8bbe\u7f6e\u73af\u5883\u53d8\u91cf SERPER_API_KEY";
    }

    @Override
    public List<Map<String, Object>> search(String query, Integer count, Boolean needContent, String oriQuestion) {
        this.requireKey();
        LinkedHashMap<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("q", query);
        body.put("num", count == null ? 10 : Math.max(1, Math.min(100, count)));
        String gl = SerperSearchClient.glOf(query);
        if (!gl.isEmpty()) {
            body.put("gl", gl);
        }
        body.put("hl", "en");
        Map<String, Object> resp = this.post("/search", body);
        List<Map<String, Object>> rows = SerperSearchClient.mapOrganic(resp);
        log.info("[SERPER] query='{}' results={}", (Object)query, (Object)rows.size());
        return rows;
    }

    static String glOf(String query) {
        if (query == null) {
            return "";
        }
        String q = query.toLowerCase(Locale.ROOT);
        if (q.contains("saudi") || q.contains("ksa") || q.contains("riyadh") || q.contains("jeddah")) {
            return "sa";
        }
        if (q.contains("kuwait")) {
            return "kw";
        }
        if (q.contains("uae") || q.contains("emirates") || q.contains("dubai") || q.contains("abu dhabi")) {
            return "ae";
        }
        if (q.contains("qatar") || q.contains("doha")) {
            return "qa";
        }
        if (q.contains("slovakia") || q.contains("slovak")) {
            return "sk";
        }
        if (q.contains("czech") || q.contains("prague")) {
            return "cz";
        }
        if (q.contains("poland") || q.contains("warsaw")) {
            return "pl";
        }
        if (q.contains("turkey") || q.contains("istanbul")) {
            return "tr";
        }
        if (q.contains("malaysia") || q.contains("kuala lumpur")) {
            return "my";
        }
        return "";
    }

    static List<Map<String, Object>> mapOrganic(Map<String, Object> resp) {
        Object object;
        Object organic;
        ArrayList<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object object2 = organic = resp == null ? null : resp.get("organic");
        if (organic instanceof List) {
            List list = (List)organic;
            java.util.Iterator it = list.iterator();
            while (it.hasNext()) {
                Object o = it.next();
                if (!(o instanceof Map)) continue;
                Map m = (Map)o;
                LinkedHashMap row = new LinkedHashMap();
                row.put("title", m.get("title"));
                row.put("url", m.get("link"));
                row.put("summary", m.get("snippet"));
                if (m.get("date") != null) {
                    row.put("date", m.get("date"));
                }
                out.add(row);
            }
        }
        if (out.isEmpty() && resp != null && (object = resp.get("knowledgeGraph")) instanceof Map) {
            Map kg = (Map)object;
            LinkedHashMap row = new LinkedHashMap();
            row.put("title", kg.get("title"));
            row.put("url", kg.get("website"));
            row.put("summary", kg.get("description"));
            out.add(row);
        }
        return out;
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
        int attempt = 0;
        while (true) {
            try {
                HttpHeaders h = new HttpHeaders();
                h.setContentType(MediaType.APPLICATION_JSON);
                h.set("X-API-KEY", this.apiKey());
                String raw = (String)this.rest.postForObject(this.baseUrl + path, (Object)new HttpEntity((Object)json, (MultiValueMap)h), String.class, new Object[0]);
                return (Map)this.objectMapper.readValue(raw, (TypeReference)new TypeReference<Map<String, Object>>(){});
            }
            catch (HttpStatusCodeException e) {
                boolean retryable;
                int code = e.getStatusCode().value();
                boolean bl = retryable = code == 408 || code == 429 || code >= 500;
                if (!retryable || attempt >= 2) {
                    throw new WebSearchException(code, SerperSearchClient.errorMessage(e), retryable);
                }
                SerperSearchClient.sleep(++attempt == 1 ? 600L : 1500L);
                continue;
            }
            catch (WebSearchException e) {
                throw e;
            }
            catch (Exception e) {
                throw new IllegalStateException("\u8c03\u7528 Serper \u5931\u8d25: " + e.getMessage(), e);
            }
        }
    }

    private String apiKey() {
        try {
            Optional<String> fromDb = this.secretSource.get(KEY_DB);
            if (fromDb.isPresent() && !fromDb.get().trim().isEmpty()) {
                return fromDb.get().trim();
            }
        }
        catch (Exception fromDb) {
            // empty catch block
        }
        String env = System.getenv("SERPER_API_KEY");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        return this.configuredKey == null ? "" : this.configuredKey.trim();
    }

    private void requireKey() {
        if (this.apiKey().isEmpty()) {
            throw new IllegalStateException(this.missingHint());
        }
    }

    private static String errorMessage(HttpStatusCodeException e) {
        String body = e.getResponseBodyAsString();
        if (body == null || body.isEmpty()) {
            return e.getStatusText();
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
}

