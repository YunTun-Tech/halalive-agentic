/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

public record AssertionResult(boolean passed, String message) {

    public static AssertionResult ok(String message) {
        return new AssertionResult(true, message == null ? "" : message);
    }

    public static AssertionResult fail(String message) {
        return new AssertionResult(false, message == null ? "" : message);
    }
}
