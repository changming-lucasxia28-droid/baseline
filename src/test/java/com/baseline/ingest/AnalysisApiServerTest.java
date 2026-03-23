package com.baseline.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class AnalysisApiServerTest {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void loadsMergedAnalysisSkippingMissingFiles() throws Exception {
        Path base = Files.createTempDirectory("analysis");
        Path dateDir = base.resolve("2026-02-10");
        Files.createDirectories(dateDir);

        ArticleAnalysis a = new ArticleAnalysis("bbc", "https://example.com/a", "t", Instant.EPOCH, null, "s", List.of("t1"), "take", "Center", "Balanced language.", Instant.EPOCH);
        String line = MAPPER.writeValueAsString(a);
        Files.writeString(dateDir.resolve("bbc.jsonl"), line + "\n", StandardCharsets.UTF_8);

        List<ArticleAnalysis> out = AnalysisApiServer.loadAnalysis(base, "2026-02-10");
        assertEquals(1, out.size());
        assertEquals("https://example.com/a", out.get(0).url());
    }
}
