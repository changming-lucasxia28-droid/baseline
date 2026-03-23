package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class SourceRegistryTest {
    @Test
    void allowlistAcceptsCorrectHosts() {
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.REUTERS, "https://www.reuters.com/world/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.BBC, "https://www.bbc.com/news"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.BBC, "https://www.bbc.co.uk/news"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.NPR, "https://www.npr.org/2026/02/06/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.AP, "https://apnews.com/article/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.BLOOMBERG, "https://www.bloomberg.com/news/articles/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.GUARDIAN, "https://www.theguardian.com/world/2026/feb/28/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.FRANCE24, "https://www.france24.com/en/europe/20260228-test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.PROPUBLICA, "https://www.propublica.org/article/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.CFR, "https://www.cfr.org/article/test"));
        assertTrue(SourceRegistry.isAllowedUrl(SourceRegistry.Source.FINANCIAL_TIMES, "https://www.ft.com/content/test"));

        assertFalse(SourceRegistry.isAllowedUrl(SourceRegistry.Source.BBC, "https://cnn.com/"));
        assertFalse(SourceRegistry.isAllowedUrl(SourceRegistry.Source.AP, "https://apnews.example.com/"));
        assertFalse(SourceRegistry.isAllowedUrl(SourceRegistry.Source.BLOOMBERG, "https://bloomberg.example.com/"));
        assertFalse(SourceRegistry.isAllowedUrl(SourceRegistry.Source.CFR, "https://cfr.example.com/test"));
        assertFalse(SourceRegistry.isAllowedUrl(SourceRegistry.Source.FINANCIAL_TIMES, "https://ft.example.com/content/test"));
    }
}
