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
 *  org.springframework.stereotype.Component
 *  org.springframework.web.client.HttpStatusCodeException
 *  org.springframework.web.client.RestTemplate
 *  org.springframework.web.util.UriComponentsBuilder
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
import java.util.Map;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class GoogleCseSearchClient
implements WebSearchProvider {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(GoogleCseSearchClient.class);
    private static final String LOG_TAG = "[GOOGLE-CSE]";
    private static final String KEY_DB = "search.google.api-key";
    private static final String CX_DB = "search.google.cx";
    private final RestTemplate rest;
    private final ObjectMapper objectMapper;
    private final SecretSource secretSource;
    private final String baseUrl;
    private final String configuredKey;
    private final String configuredCx;

    public GoogleCseSearchClient(RestTemplateBuilder builder, ObjectMapper objectMapper, SecretSource secretSource, @Value(value="${agentic.search.google.base-url:https://www.googleapis.com/customsearch/v1}") String baseUrl, @Value(value="${agentic.search.google.api-key:}") String configuredKey, @Value(value="${agentic.search.google.cx:}") String configuredCx) {
        this.rest = builder.setConnectTimeout(Duration.ofSeconds(5L)).setReadTimeout(Duration.ofSeconds(30L)).build();
        this.objectMapper = objectMapper;
        this.secretSource = secretSource;
        this.baseUrl = baseUrl;
        this.configuredKey = configuredKey;
        this.configuredCx = configuredCx;
        log.info("[GOOGLE-CSE] keyConfigured={} cxConfigured={}", (Object)(!this.apiKey().isEmpty() ? 1 : 0), (Object)(!this.cx().isEmpty() ? 1 : 0));
    }

    @Override
    public String name() {
        return "googlecse";
    }

    @Override
    public boolean ready() {
        return !this.apiKey().isEmpty() && !this.cx().isEmpty();
    }

    @Override
    public String missingHint() {
        return "\u7f51\u9875\u641c\u7d22\u672a\u914d\u7f6e\uff1a\u7cfb\u7edf\u914d\u7f6e\u52a0 search.google.api-key \u4e0e search.google.cx\uff08Google Custom Search JSON API \u7684 Key \u4e0e\u641c\u7d22\u5f15\u64ce ID\uff09";
    }

    @Override
    public List<Map<String, Object>> search(String query, Integer count, Boolean needContent, String oriQuestion) {
        if (!this.ready()) {
            throw new IllegalStateException(this.missingHint());
        }
        int num = count == null ? 10 : Math.max(1, Math.min(10, count));
        String url = UriComponentsBuilder.fromHttpUrl((String)this.baseUrl).queryParam("key", new Object[]{this.apiKey()}).queryParam("cx", new Object[]{this.cx()}).queryParam("q", new Object[]{query}).queryParam("num", new Object[]{num}).build().encode().toUriString();
        Map<String, Object> resp = this.get(url);
        List<Map<String, Object>> rows = GoogleCseSearchClient.mapItems(resp);
        log.info("[GOOGLE-CSE] query='{}' results={}", (Object)query, (Object)rows.size());
        return rows;
    }

    static List<Map<String, Object>> mapItems(Map<String, Object> resp) {
        Object items;
        ArrayList<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        Object object = items = resp == null ? null : resp.get("items");
        if (items instanceof List) {
            List list = (List)items;
            for (Object o : list) {
                if (!(o instanceof Map)) continue;
                Map m = (Map)o;
                LinkedHashMap row = new LinkedHashMap();
                row.put("title", m.get("title"));
                row.put("url", m.get("link"));
                row.put("summary", m.get("snippet"));
                out.add(row);
            }
        }
        return out;
    }

    /*
     * Loose catch block
     */
    private Map<String, Object> get(String url) {
        int attempt = 0;
        while (true) {
            try {
                String raw = (String)this.rest.getForObject(url, String.class, new Object[0]);
                return (Map)this.objectMapper.readValue(raw, (TypeReference)new TypeReference<Map<String, Object>>(){});
            }
            catch (HttpStatusCodeException e) {
                boolean retryable;
                int code = e.getStatusCode().value();
                boolean bl = retryable = code == 408 || code == 429 || code >= 500;
                if (!retryable || attempt >= 2) {
                    throw new WebSearchException(code, GoogleCseSearchClient.errorMessage(e), retryable);
                }
                GoogleCseSearchClient.sleep(++attempt == 1 ? 600L : 1500L);
                continue;
            }
            catch (WebSearchException e) {
                throw e;
            }
            catch (Exception e) {
            throw new IllegalStateException("\u8c03\u7528 Google CSE \u5931\u8d25: " + e.getMessage(), e);
            }
        }
    }

    private String apiKey() {
        return GoogleCseSearchClient.firstNonBlank(this.fromDb(KEY_DB), System.getenv("GOOGLE_CSE_API_KEY"), this.configuredKey);
    }

    private String cx() {
        return GoogleCseSearchClient.firstNonBlank(this.fromDb(CX_DB), System.getenv("GOOGLE_CSE_CX"), this.configuredCx);
    }

    private String fromDb(String key) {
        try {
            return this.secretSource.get(key).map(String::trim).orElse("");
        }
        catch (Exception ignore) {
            return "";
        }
    }

    private static String firstNonBlank(String ... vals) {
        for (String v : vals) {
            if (v == null || v.trim().isEmpty()) continue;
            return v.trim();
        }
        return "";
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

