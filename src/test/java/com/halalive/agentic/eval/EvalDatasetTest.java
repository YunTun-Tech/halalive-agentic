package com.halalive.agentic.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvalDatasetTest {

    @Test
    void parsesJsonlSkippingBlankAndComments() throws Exception {
        String jsonl = "# comment\n\n"
                + "{\"id\":\"c1\",\"input\":{\"text\":\"MOQ\"},\"assertions\":[{\"type\":\"contains\",\"value\":\"5000\"},{\"type\":\"toolCalled\",\"tool\":\"get_moq\"}],\"tags\":[\"moq\"]}\n"
                + "{\"id\":\"c2\",\"input\":{\"text\":\"hi\"},\"assertions\":[{\"type\":\"maxSteps\",\"max\":4},{\"type\":\"regex\",\"pattern\":\"ok\"}]}\n";
        EvalDataset.Dataset ds = EvalDataset.loadJsonlText("d", 1, jsonl, null);
        assertEquals("d", ds.key());
        assertEquals(2, ds.cases().size());
        EvalDataset.Case c1 = ds.cases().get(0);
        assertEquals("c1", c1.id());
        assertEquals("MOQ", c1.input().get("text"));
        assertEquals(2, c1.assertions().size());
        assertEquals("contains", c1.assertions().get(0).type());
        assertEquals("toolCalled", c1.assertions().get(1).type());
        assertEquals(List.of("moq"), c1.tags());
        assertEquals("maxSteps", ds.cases().get(1).assertions().get(0).type());
    }

    @Test
    void unknownAssertionTypeFailsWithLineNumber() {
        String jsonl = "{\"id\":\"c1\",\"input\":{},\"assertions\":[]}\n"
                + "{\"id\":\"c2\",\"input\":{},\"assertions\":[{\"type\":\"nope\"}]}\n";
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> EvalDataset.loadJsonlText("d", 1, jsonl, null));
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());
        assertTrue(e.getMessage().contains("nope"), e.getMessage());
    }

    @Test
    void missingIdIsRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> EvalDataset.loadJsonlText("d", 1, "{\"input\":{}}\n", null));
        assertTrue(e.getMessage().contains("case id is required"), e.getMessage());
    }
}
