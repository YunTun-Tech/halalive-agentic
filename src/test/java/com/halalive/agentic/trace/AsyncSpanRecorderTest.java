package com.halalive.agentic.trace;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncSpanRecorderTest {

    private TraceSpan span(String id) {
        return new TraceSpan("t", id, null, TraceSpan.Kind.TOOL, "tool." + id,
                TraceSpan.STATUS_OK, 0, 1, 0, 0, 0, null, null, null);
    }

    @Test
    void recordDoesNotBlockWhenDelegateIsSlow() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AsyncSpanRecorder async = new AsyncSpanRecorder(s -> {
            try {
                release.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }, 16);
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 100; i++) {
            async.record(span("s" + i));
        }
        long cost = System.currentTimeMillis() - t0;
        assertTrue(cost < 200, "record 不能阻塞业务线程，实际=" + cost + "ms");
        assertTrue(async.dropped() > 0, "超过容量应丢弃");
        release.countDown();
        async.close();
    }

    @Test
    void closeFlushesQueuedSpansAndSwallowsDelegateErrors() {
        List<String> seen = new CopyOnWriteArrayList<>();
        AsyncSpanRecorder async = new AsyncSpanRecorder(s -> {
            if (s.name().equals("bad")) {
                throw new IllegalStateException("db down");
            }
            seen.add(s.name());
        }, 64);
        async.record(span("a"));
        async.record(new TraceSpan("t", "bad", null, TraceSpan.Kind.TOOL, "bad",
                TraceSpan.STATUS_OK, 0, 1, 0, 0, 0, null, null, null));
        async.record(span("b"));
        async.close();
        assertEquals(2, seen.size());
        assertEquals(1, async.failed());
    }
}
