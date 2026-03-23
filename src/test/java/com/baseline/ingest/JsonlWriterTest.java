package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class JsonlWriterTest {
    @Test
    void writesJsonl() throws Exception {
        Path tmpDir = Files.createTempDirectory("jsonl");
        Path out = tmpDir.resolve("out.jsonl");
        List<OutletArticle> items = List.of(
                new OutletArticle("bbc", "https://bbc.com/a", "A", Instant.EPOCH, "C1", null, Instant.EPOCH),
                new OutletArticle("bbc", "https://bbc.com/b", "B", Instant.EPOCH, "C2", null, Instant.EPOCH)
        );
        JsonlWriter.write(out, items);
        List<String> lines = Files.readAllLines(out);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("\"url\":\"https://bbc.com/a\""));
    }
}
