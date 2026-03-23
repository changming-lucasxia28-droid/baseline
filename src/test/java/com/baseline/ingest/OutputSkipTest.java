package com.baseline.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class OutputSkipTest {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void readsExistingUrls() throws Exception {
        Path temp = Files.createTempFile("analysis", ".jsonl");
        ArticleAnalysis a = new ArticleAnalysis("bbc", "https://example.com/a", "t", Instant.EPOCH, null, "s", java.util.List.of("t1"), "take", "Center", "Balanced language.", Instant.EPOCH);
        String line = MAPPER.writeValueAsString(a);
        Files.writeString(temp, line + "\n", StandardCharsets.UTF_8);

        Set<String> urls = invokeReadExistingUrls(temp);
        assertTrue(urls.contains("https://example.com/a"));
    }

    private Set<String> invokeReadExistingUrls(Path out) throws Exception {
        var m = OutletAnalyzeApp.class.getDeclaredMethod("readExistingUrls", Path.class);
        m.setAccessible(true);
        return (Set<String>) m.invoke(null, out);
    }
}
