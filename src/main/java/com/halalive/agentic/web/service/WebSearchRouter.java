/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.springframework.beans.factory.annotation.Value
 *  org.springframework.stereotype.Component
 */
package com.halalive.agentic.web.service;

import com.halalive.agentic.web.api.SecretSource;
import com.halalive.agentic.web.api.WebSearchException;
import com.halalive.agentic.web.api.WebSearchProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WebSearchRouter {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(WebSearchRouter.class);
    public static final String PROVIDER_DB = "search.provider";
    public static final String DEFAULT_ORDER = "deepseek,serper,googlecse";
    private final Map<String, WebSearchProvider> providers = new LinkedHashMap<String, WebSearchProvider>();
    private final SecretSource secretSource;
    private final String configuredProvider;

    public WebSearchRouter(List<WebSearchProvider> all, SecretSource secretSource, @Value(value="${agentic.search.provider:}") String configuredProvider, @Value(value="${agentic.web.search.order:deepseek,serper,googlecse}") String order) {
        for (String name : order.split(",")) {
            String n = name.trim();
            if (n.isEmpty()) continue;
            all.stream().filter(p -> n.equalsIgnoreCase(p.name())).findFirst().ifPresent(p -> this.providers.put(n.toLowerCase(Locale.ROOT), (WebSearchProvider)p));
        }
        for (WebSearchProvider p2 : all) {
            this.providers.putIfAbsent(p2.name().toLowerCase(Locale.ROOT), p2);
        }
        this.secretSource = secretSource;
        this.configuredProvider = configuredProvider;
        log.info("[SEARCH-ROUTER] providers={} active={} hint={}", new Object[]{this.providers.keySet(), this.name(this.active()), this.status()});
    }

    public String wanted() {
        String fromDb;
        try {
            fromDb = this.secretSource.get(PROVIDER_DB, "").trim();
        }
        catch (Exception ignore) {
            fromDb = "";
        }
        if (!fromDb.isEmpty()) {
            return fromDb;
        }
        String env = System.getenv("SEARCH_PROVIDER");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        return this.configuredProvider == null ? "" : this.configuredProvider.trim();
    }

    public WebSearchProvider active() {
        String picked = WebSearchRouter.pick(this.wanted(), this.providers.keySet().stream().toList(), n -> this.providers.containsKey(n) && this.providers.get(n).ready());
        if (picked == null) {
            return null;
        }
        return this.providers.get(picked);
    }

    public String name(WebSearchProvider p) {
        return p == null ? "none" : p.name();
    }

    public boolean ready() {
        WebSearchProvider p = this.active();
        return p != null && p.ready();
    }

    static String pick(String wanted, List<String> order, Predicate<String> ready) {
        if (wanted != null && !wanted.trim().isEmpty() && !"auto".equalsIgnoreCase(wanted.trim())) {
            String w = wanted.trim().toLowerCase(Locale.ROOT);
            if (order.contains(w)) {
                return w;
            }
            log.warn("[SEARCH-ROUTER] unknown search.provider='{}', fallback to auto (order={})", (Object)wanted, order);
        }
        for (String n : order) {
            if (!ready.test(n)) continue;
            return n;
        }
        return null;
    }

    public String status() {
        WebSearchProvider active = this.active();
        ArrayList<String> ready = new ArrayList<String>();
        ArrayList<String> missing = new ArrayList<String>();
        for (Map.Entry<String, WebSearchProvider> e : this.providers.entrySet()) {
            if (e.getValue().ready()) {
                ready.add(e.getKey());
                continue;
            }
            missing.add(e.getKey());
        }
        return "\u5f53\u524d\u540e\u7aef=" + this.name(active) + "\uff1b\u5df2\u914d\u7f6e=" + (ready.isEmpty() ? "\u65e0" : String.join((CharSequence)",", ready)) + "\uff1b\u672a\u914d\u7f6e=" + (missing.isEmpty() ? "\u65e0" : String.join((CharSequence)",", missing));
    }

    public String missingHint() {
        WebSearchProvider p = this.active();
        return p == null ? "\u7f51\u9875\u641c\u7d22\u6ca1\u6709\u4efb\u4f55\u53ef\u7528\u540e\u7aef\uff1a" + this.status() + "\uff1b\u81f3\u5c11\u914d\u4e00\u4e2a\uff08search.serper.api-key \u6216 search.google.api-key + search.google.cx\uff09" : p.missingHint();
    }

    public List<Map<String, Object>> search(String query, Integer count, Boolean needContent, String oriQuestion) {
        WebSearchProvider p = this.active();
        if (p == null) {
            throw new WebSearchException(0, this.missingHint(), false);
        }
        if (!p.ready()) {
            throw new WebSearchException(0, p.missingHint(), false);
        }
        return p.search(query, count, needContent, oriQuestion);
    }
}

