/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

import com.halalive.agentic.prompt.EvalVerdictPort;

import java.util.Locale;
import java.util.regex.Pattern;

/** 内建断言集合；全部无状态、纯函数。 */
public final class EvalAssertions {

    private EvalAssertions() {
    }

    public record Contains(String value, boolean ignoreCase) implements Assertion {
        public Contains(String value) {
            this(value, true);
        }

        @Override
        public String type() {
            return "contains";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            String a = ctx.answer() == null ? "" : ctx.answer();
            String v = value == null ? "" : value;
            boolean hit = ignoreCase
                    ? a.toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT)) : a.contains(v);
            return hit ? AssertionResult.ok("contains " + v) : AssertionResult.fail("missing: " + v);
        }
    }

    public record NotContains(String value, boolean ignoreCase) implements Assertion {
        public NotContains(String value) {
            this(value, true);
        }

        @Override
        public String type() {
            return "notContains";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            String a = ctx.answer() == null ? "" : ctx.answer();
            String v = value == null ? "" : value;
            boolean hit = ignoreCase
                    ? a.toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT)) : a.contains(v);
            return hit ? AssertionResult.fail("forbidden: " + v) : AssertionResult.ok("no " + v);
        }
    }

    public record Regex(String pattern) implements Assertion {
        @Override
        public String type() {
            return "regex";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            try {
                boolean hit = Pattern.compile(pattern).matcher(ctx.answer() == null ? "" : ctx.answer()).find();
                return hit ? AssertionResult.ok("regex") : AssertionResult.fail("regex not matched: " + pattern);
            } catch (RuntimeException e) {
                return AssertionResult.fail("invalid regex: " + pattern);
            }
        }
    }

    public record ToolCalled(String tool) implements Assertion {
        @Override
        public String type() {
            return "toolCalled";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            return ctx.toolNames().contains(tool) ? AssertionResult.ok("tool called " + tool)
                    : AssertionResult.fail("tool not called: " + tool);
        }
    }

    public record ToolNotCalled(String tool) implements Assertion {
        @Override
        public String type() {
            return "toolNotCalled";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            return ctx.toolNames().contains(tool) ? AssertionResult.fail("tool should not be called: " + tool)
                    : AssertionResult.ok("tool not called " + tool);
        }
    }

    public record MaxSteps(int max) implements Assertion {
        @Override
        public String type() {
            return "maxSteps";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            return ctx.steps() <= max ? AssertionResult.ok("steps " + ctx.steps())
                    : AssertionResult.fail("steps " + ctx.steps() + " > " + max);
        }
    }

    public record MaxLatencyMs(long max) implements Assertion {
        @Override
        public String type() {
            return "maxLatencyMs";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            return ctx.elapsedMs() <= max ? AssertionResult.ok("latency " + ctx.elapsedMs())
                    : AssertionResult.fail("latency " + ctx.elapsedMs() + "ms > " + max + "ms");
        }
    }

    public record Verdict(EvalVerdictPort port, String expectVerdict, int minScore) implements Assertion {
        @Override
        public String type() {
            return "verdict";
        }

        @Override
        public AssertionResult check(EvalContext ctx) {
            String text = ctx.answer();
            String v = port == null ? "UNKNOWN" : port.verdict(text);
            int s = port == null ? 0 : port.score(text);
            String exp = expectVerdict == null ? "" : expectVerdict.trim().toUpperCase(Locale.ROOT);
            if (!exp.isEmpty() && !exp.equals(v)) {
                String reason = port == null ? "" : port.firstReason(text);
                return AssertionResult.fail("verdict " + v + ", expect " + exp
                        + (reason == null || reason.isEmpty() ? "" : " (" + reason + ")"));
            }
            if (minScore > 0 && s < minScore) {
                return AssertionResult.fail("score " + s + " < " + minScore);
            }
            return AssertionResult.ok("verdict " + v + " score " + s);
        }
    }
}
