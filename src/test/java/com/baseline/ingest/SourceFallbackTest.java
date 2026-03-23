package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class SourceFallbackTest {
    @Test
    void findsLatestNonEmptySourceDate() throws Exception {
        Path base = Files.createTempDirectory("analysis-fallback");
        Path d1 = base.resolve("2026-02-10");
        Path d2 = base.resolve("2026-02-11");
        Path d3 = base.resolve("2026-02-12");
        Files.createDirectories(d1);
        Files.createDirectories(d2);
        Files.createDirectories(d3);

        Files.writeString(d1.resolve("ap.jsonl"), "{\"url\":\"https://x\"}\n", StandardCharsets.UTF_8);
        Files.writeString(d2.resolve("ap.jsonl"), "", StandardCharsets.UTF_8);
        // d3 missing ap.jsonl

        String fallback = AnalysisBrowserApp.findLatestNonEmptyAnalysisDate(base, "ap", "2026-02-12");
        assertEquals("2026-02-10", fallback);
    }
}
