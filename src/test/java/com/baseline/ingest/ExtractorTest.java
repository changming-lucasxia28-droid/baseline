package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

public class ExtractorTest {
    @Test
    void extractorReturnsContent() {
        String html = """
                <html><head><title>Test</title></head>
                <body><article><p>Para one.</p><p>Para two.</p></article></body></html>
                """;
        OutletArticle a = new ReutersExtractor().extract("https://www.reuters.com/world/test", html);
        assertNotNull(a);
        assertNotNull(a.content());
        assertTrue(a.content().contains("Para one"));
    }

    @Test
    void extractorParsesOffsetPublishedTime() {
        String html = """
                <html><head>
                <meta property="article:published_time" content="2026-03-02T10:15:00+01:00">
                </head>
                <body><article><p>Para one.</p></article></body></html>
                """;
        OutletArticle a = new France24Extractor().extract("https://www.france24.com/en/test-story", html);
        assertNotNull(a);
        assertEquals(Instant.parse("2026-03-02T09:15:00Z"), a.publishedAt());
    }

    @Test
    void extractorFallsBackToStructuredDateFields() {
        String html = """
                <html><head>
                <meta itemprop="datePublished" content="2026-03-03T14:40:00Z">
                </head>
                <body>
                  <time datetime="2026-03-03T14:40:00Z"></time>
                  <article><p>Story body.</p></article>
                </body></html>
                """;
        OutletArticle a = new CfrExtractor().extract("https://www.cfr.org/in-brief/example", html);
        assertNotNull(a);
        assertEquals(Instant.parse("2026-03-03T14:40:00Z"), a.publishedAt());
    }
}
