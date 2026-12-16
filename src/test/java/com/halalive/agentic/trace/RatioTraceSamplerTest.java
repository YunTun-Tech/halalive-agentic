package com.halalive.agentic.trace;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RatioTraceSamplerTest {

    @Test
    void alwaysAndZero() {
        assertTrue(new RatioTraceSampler(1.0).sample("any"));
        assertFalse(new RatioTraceSampler(0.0).sample("any"));
        assertTrue(TraceSampler.always().sample("any"));
    }

    @Test
    void sameTraceIdAlwaysSameDecision() {
        RatioTraceSampler sampler = new RatioTraceSampler(0.5);
        for (int i = 0; i < 100; i++) {
            String id = "trace-" + i;
            assertEquals(sampler.sample(id), sampler.sample(id));
        }
    }

    @Test
    void halfRatioHitsAboutHalf() {
        RatioTraceSampler sampler = new RatioTraceSampler(0.5);
        int hits = 0;
        for (int i = 0; i < 1000; i++) {
            if (sampler.sample("trace-id-" + i)) {
                hits++;
            }
        }
        assertTrue(hits >= 400 && hits <= 600, "hits=" + hits);
    }
}
