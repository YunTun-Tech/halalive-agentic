/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  lombok.Generated
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.halalive.agentic.web.service;

import java.net.URI;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import lombok.Generated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DeepSeekRateLimiter {
    @Generated
    private static final Logger log = LoggerFactory.getLogger(DeepSeekRateLimiter.class);
    public static final double OFFICIAL_SEARCH_QPS = 100.0;
    public static final double OFFICIAL_FETCH_QPS = 25.0;
    public static final double DEFAULT_SEARCH_QPS = 90.0;
    public static final double DEFAULT_FETCH_QPS = 20.0;
    public static final double DEFAULT_DOMAIN_QPS = 3.0;
    private final long searchIntervalNanos;
    private final long fetchIntervalNanos;
    private final long domainIntervalNanos;
    private long nextSearchNanos;
    private long nextFetchNanos;
    private final Map<String, Long> nextDomainNanos = new HashMap<String, Long>();

    public DeepSeekRateLimiter(double searchQps, double fetchQps, double domainQps) {
        this.searchIntervalNanos = DeepSeekRateLimiter.intervalNanos(searchQps, 90.0);
        this.fetchIntervalNanos = DeepSeekRateLimiter.intervalNanos(fetchQps, 20.0);
        this.domainIntervalNanos = DeepSeekRateLimiter.intervalNanos(domainQps, 3.0);
    }

    public static DeepSeekRateLimiter defaults() {
        return new DeepSeekRateLimiter(90.0, 20.0, 3.0);
    }

    public void acquireSearch() {
        DeepSeekRateLimiter.sleepNanos(this.reserveSearch(System.nanoTime()));
    }

    public void acquireFetch(String url) {
        DeepSeekRateLimiter.sleepNanos(this.reserveFetch(DeepSeekRateLimiter.domainOf(url), System.nanoTime()));
    }

    synchronized long reserveSearch(long nowNanos) {
        long wait = Math.max(0L, this.nextSearchNanos - nowNanos);
        this.nextSearchNanos = Math.max(nowNanos, this.nextSearchNanos) + this.searchIntervalNanos;
        return wait;
    }

    synchronized long reserveFetch(String domain, long nowNanos) {
        long waitGlobal = Math.max(0L, this.nextFetchNanos - nowNanos);
        String key = domain == null ? "" : domain.toLowerCase(Locale.ROOT).trim();
        long waitDomain = 0L;
        if (!key.isEmpty()) {
            long nextDomain = this.nextDomainNanos.getOrDefault(key, 0L);
            waitDomain = Math.max(0L, nextDomain - nowNanos);
        }
        long wait = Math.max(waitGlobal, waitDomain);
        long readyAt = Math.max(nowNanos, Math.max(this.nextFetchNanos, key.isEmpty() ? nowNanos : this.nextDomainNanos.getOrDefault(key, 0L)));
        this.nextFetchNanos = readyAt + this.fetchIntervalNanos;
        if (!key.isEmpty()) {
            this.nextDomainNanos.put(key, readyAt + this.domainIntervalNanos);
            if (this.nextDomainNanos.size() > 500) {
                this.nextDomainNanos.entrySet().removeIf(e -> (Long)e.getValue() < nowNanos);
            }
        }
        return wait;
    }

    public String describe() {
        return "search=" + DeepSeekRateLimiter.nsToQps(this.searchIntervalNanos) + "qps, fetch=" + DeepSeekRateLimiter.nsToQps(this.fetchIntervalNanos) + "qps, domain=" + DeepSeekRateLimiter.nsToQps(this.domainIntervalNanos) + "qps";
    }

    static long intervalNanos(double qps, double fallback) {
        double q = qps > 0.0 ? qps : fallback;
        return (long)(1.0E9 / q);
    }

    private static String nsToQps(long intervalNanos) {
        return String.format(Locale.ROOT, "%.0f", 1.0E9 / (double)Math.max(1L, intervalNanos));
    }

    private static void sleepNanos(long nanos) {
        if (nanos <= 0L) {
            return;
        }
        try {
            long ms = nanos / 1000000L;
            int ns = (int)(nanos % 1000000L);
            Thread.sleep(ms, ns);
        }
        catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    static String domainOf(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        }
        catch (Exception e) {
            return "";
        }
    }
}

