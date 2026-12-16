/*
 * Copyright (c) 2026 HalaLive.
 */
package com.halalive.agentic.eval;

/** 一条用例断言。type() 用于 JSONL/DB 反序列化与失败信息归类。 */
public interface Assertion {

    String type();

    AssertionResult check(EvalContext ctx);
}
