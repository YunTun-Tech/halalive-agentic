/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

public enum QualityTier {
    HIGH(3),
    NORMAL(2),
    UNKNOWN(1),
    LOW(0),
    DROP(-1);

    public static final double RERANK_GOOD = 1.5;
    public static final double RERANK_DROP = 0.5;
    public static final int AUTHORITY_GOOD = 3;
    private final int rank;

    private QualityTier(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return this.rank;
    }

    public boolean dropped() {
        return this == DROP;
    }

    public boolean citable() {
        return this == HIGH;
    }

    public static QualityTier of(Double rerankScore, Integer authority) {
        int auth;
        boolean hasRerank = rerankScore != null;
        int n = auth = authority == null ? -1 : authority;
        if (!hasRerank && auth < 0) {
            return UNKNOWN;
        }
        if (hasRerank && rerankScore < 0.5 && auth < 3) {
            return DROP;
        }
        if (hasRerank && rerankScore >= 1.5 || auth >= 3) {
            return HIGH;
        }
        if (hasRerank && rerankScore < 1.0) {
            return LOW;
        }
        return NORMAL;
    }

    public static QualityTier parse(String name) {
        if (name == null) {
            return UNKNOWN;
        }
        try {
            return QualityTier.valueOf(name.trim().toUpperCase());
        }
        catch (Exception e) {
            return UNKNOWN;
        }
    }
}

