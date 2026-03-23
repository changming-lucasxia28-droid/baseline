package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class SnippetUtilTest {
    @Test
    void trimsAtSentenceBoundary() {
        String content = "First sentence. Second sentence is here. Third sentence follows.";
        String snip = SnippetUtil.snippet(content, 30);
        assertTrue(snip.endsWith("."));
        assertTrue(snip.length() <= 30);
    }

    @Test
    void returnsFullIfShort() {
        String content = "Short.";
        String snip = SnippetUtil.snippet(content, 200);
        assertEquals("Short.", snip);
    }
}
