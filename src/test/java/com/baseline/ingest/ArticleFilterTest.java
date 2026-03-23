package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

public class ArticleFilterTest {
    @Test
    void acceptsSufficientContent() {
        String content = "Para one is long enough to count.\n\nPara two is also long enough to count.\n\nPara three is long enough too.";
        OutletArticle a = new OutletArticle("bbc", "u", "t", Instant.EPOCH, content, null, Instant.EPOCH);
        assertTrue(ArticleFilter.isArticlePage(a, 50, 3));
    }

    @Test
    void rejectsShortOrMissingContent() {
        OutletArticle a = new OutletArticle("bbc", "u", "t", Instant.EPOCH, "short", null, Instant.EPOCH);
        assertFalse(ArticleFilter.isArticlePage(a, 50, 3));
        OutletArticle b = new OutletArticle("bbc", "u", "", Instant.EPOCH, "content", null, Instant.EPOCH);
        assertFalse(ArticleFilter.isArticlePage(b, 50, 1));
    }
}
