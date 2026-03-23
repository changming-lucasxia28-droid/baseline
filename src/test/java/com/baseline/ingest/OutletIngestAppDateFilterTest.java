package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

public class OutletIngestAppDateFilterTest {
    @Test
    void extractsDateFromSlashUrl() {
        LocalDate d = OutletIngestApp.dateFromUrl("https://www.npr.org/2026/02/23/some-story");
        assertEquals(LocalDate.of(2026, 2, 23), d);
    }

    @Test
    void extractsDateFromDashUrl() {
        LocalDate d = OutletIngestApp.dateFromUrl("https://example.com/news/2026-02-23-headline");
        assertEquals(LocalDate.of(2026, 2, 23), d);
    }

    @Test
    void extractsDateFromCompactUrl() {
        LocalDate d = OutletIngestApp.dateFromUrl("https://www.france24.com/en/europe/20260303-example-story");
        assertEquals(LocalDate.of(2026, 3, 3), d);
    }

    @Test
    void matchesOnPublishedAtDate() {
        LocalDate target = LocalDate.of(2026, 2, 23);
        assertTrue(OutletIngestApp.matchesTargetDate(
                Instant.parse("2026-02-23T12:00:00Z"),
                "https://example.com/old-2026-02-20-story",
                target
        ));
    }

    @Test
    void fallsBackToUrlDateWhenPublishedAtMissing() {
        LocalDate target = LocalDate.of(2026, 2, 23);
        assertTrue(OutletIngestApp.matchesTargetDate(
                null,
                "https://www.npr.org/2026/02/23/story",
                target
        ));
        assertFalse(OutletIngestApp.matchesTargetDate(
                null,
                "https://www.npr.org/2026/02/21/story",
                target
        ));
    }
}
