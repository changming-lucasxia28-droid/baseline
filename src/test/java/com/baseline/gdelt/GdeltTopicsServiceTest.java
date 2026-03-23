package com.baseline.gdelt;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class GdeltTopicsServiceTest {

    @Test
    void extractsLatestZipNameFromIndexHtml() {
        String html = """
                <html><body>
                <a href="20260301.export.CSV.zip">older-day</a>
                <a href="20260302000000.export.CSV.zip">old</a>
                <a href="20260303001500.export.CSV.zip">new</a>
                <a href="20260302235959.export.csv.zip">middle-lowercase-ext</a>
                </body></html>
                """;
        assertEquals("20260303001500.export.CSV.zip", GdeltTopicsService.extractLatestZipName(html));
    }

    @Test
    void tokenizesUrlAndSkipsNoise() {
        Set<String> tokens = GdeltTopicsService.tokensFromUrl("https://example.com/world/iran-nuclear-talks-live-update-2026/index.html");
        assertTrue(tokens.contains("iran"));
        assertTrue(tokens.contains("nuclear"));
        assertTrue(tokens.contains("talks"));
        assertFalse(tokens.contains("live"));
        assertFalse(tokens.contains("update"));
        assertFalse(tokens.contains("html"));
        assertFalse(tokens.contains("index"));
    }

    @Test
    void analyzesExtractedFileProducesTopicsAndDomains() throws Exception {
        Path temp = Files.createTempFile("gdelt-events", ".csv");
        String row1 = "a\tb\tc\thttps://www.bbc.com/news/world-iran-nuclear-talks\n";
        String row2 = "a\tb\tc\thttps://www.reuters.com/world/middle-east/iran-oil-shipping-risks\n";
        Files.writeString(temp, row1 + row2, StandardCharsets.UTF_8);

        GdeltTopicsService.GdeltTopicsReport report = GdeltTopicsService.analyzeExtracted(temp, 1000);
        assertEquals(2, report.rowsWithUrl());
        assertFalse(report.topTopics().isEmpty());
        assertEquals("bbc.com", report.topDomains().get(0).name());
    }
}
