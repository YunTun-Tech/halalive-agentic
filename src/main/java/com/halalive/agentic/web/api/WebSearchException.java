/*
 * Decompiled with CFR 0.152.
 */
package com.halalive.agentic.web.api;

public class WebSearchException
extends RuntimeException {
    private final int status;
    private final boolean retryable;

    public WebSearchException(int status, String message, boolean retryable) {
        super(message);
        this.status = status;
        this.retryable = retryable;
    }

    public WebSearchException(int status, String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.retryable = retryable;
    }

    public int getStatus() {
        return this.status;
    }

    public boolean isRetryable() {
        return this.retryable;
    }
}

