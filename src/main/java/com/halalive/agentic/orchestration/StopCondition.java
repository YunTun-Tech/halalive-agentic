/*
 * MIT License
 *
 * Copyright (c) 2026 halalive.com
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */


package com.halalive.agentic.orchestration;

import com.halalive.agentic.agent.AgentResult;

import java.util.List;
import java.util.Map;

/**
 * 结束时机端口：引擎每跑完一轮工具调用就问一次「还要不要继续」。
 *
 * <p>框架只提供这个钩子（何时有机会停、拿到的进度数据长什么样）；「哪些字段算齐、什么算闸门不放行」
 * 属于业务口径，由业务包实现。没有实现时引擎按 maxSteps 兜底。</p>
 */
public interface StopCondition {

    /** 通过 {@code AgentContext.extensions()} 传进引擎的键。 */
    String KEY = "agentic.stopCondition";

    Decision evaluate(Progress progress);

    /** 一轮结束时的进度快照。 */
    record Progress(int iteration, int maxIterations,
                    List<AgentResult.ToolCallRecord> toolCalls,
                    Map<String, Object> input) {
    }

    /** 判定结果：继续 / 已齐（正常收尾）/ 停滞（提前收尾并说明缺什么）。 */
    record Decision(Verdict verdict, String reason, List<String> missing) {

        public static Decision cont() {
            return new Decision(Verdict.CONTINUE, null, List.of());
        }

        public static Decision covered(String reason) {
            return new Decision(Verdict.COVERED, reason, List.of());
        }

        public static Decision stalled(String reason, List<String> missing) {
            return new Decision(Verdict.STALLED, reason, missing == null ? List.of() : List.copyOf(missing));
        }
    }

    enum Verdict {
        CONTINUE, COVERED, STALLED
    }
}
