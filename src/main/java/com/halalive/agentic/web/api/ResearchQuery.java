/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

public class ResearchQuery {
    private String query;
    private int count = 8;
    private int readTop = 0;
    private String oriQuestion;
    private boolean needContent = false;
    private String localization;

    public ResearchQuery() {
    }

    public ResearchQuery(String query) {
        this.query = query;
    }

    public static ResearchQuery of(String query, int count) {
        ResearchQuery q = new ResearchQuery(query);
        q.count = count;
        return q;
    }

    public String getQuery() {
        return this.query;
    }

    public ResearchQuery setQuery(String query) {
        this.query = query;
        return this;
    }

    public int getCount() {
        return this.count;
    }

    public ResearchQuery setCount(int count) {
        this.count = count;
        return this;
    }

    public int getReadTop() {
        return this.readTop;
    }

    public ResearchQuery setReadTop(int readTop) {
        this.readTop = readTop;
        return this;
    }

    public String getOriQuestion() {
        return this.oriQuestion;
    }

    public ResearchQuery setOriQuestion(String oriQuestion) {
        this.oriQuestion = oriQuestion;
        return this;
    }

    public boolean isNeedContent() {
        return this.needContent;
    }

    public ResearchQuery setNeedContent(boolean needContent) {
        this.needContent = needContent;
        return this;
    }

    public String getLocalization() {
        return this.localization;
    }

    public ResearchQuery setLocalization(String localization) {
        this.localization = localization;
        return this;
    }
}

