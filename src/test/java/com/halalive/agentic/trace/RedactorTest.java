package com.halalive.agentic.trace;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedactorTest {

    @Test
    void masksEmailPhoneAndKeys() {
        String raw = "联系 a.b@halalive.com 或 +86 138-0013-8000，key sk-abcdef123456 Bearer abc.def.ghi12345";
        String out = Redactor.redact(raw);
        assertTrue(out.contains("[email]"), out);
        assertTrue(out.contains("[phone]"), out);
        assertTrue(out.contains("[key]"), out);
        assertTrue(!out.contains("halalive.com"), out);
        assertTrue(!out.contains("sk-abcdef"), out);
    }

    @Test
    void summaryClipsToMax() {
        String s = Redactor.summary("x".repeat(100) + " a@b.com", 20);
        assertEquals(20, s.length());
        assertTrue(s.endsWith("…"));
        assertNull(Redactor.clip(null, 10));
        assertEquals("abc", Redactor.clip("abc", 10));
    }
}
