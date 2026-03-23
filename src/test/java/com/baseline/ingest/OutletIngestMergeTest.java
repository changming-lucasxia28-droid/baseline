package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class OutletIngestMergeTest {
    @Test
    void mergeTitleUsesNewsApiWhenExtractorIsWeak() {
        OutletIngestApp.FieldChoice c = OutletIngestApp.mergeTitle("Home", "Feed Headline", "Strong NewsAPI Headline");
        assertEquals("Strong NewsAPI Headline", c.valueString());
        assertEquals("newsapi", c.source());
    }

    @Test
    void mergePublishedAtPrefersInDateSource() {
        LocalDate target = LocalDate.of(2026, 3, 4);
        Instant extractor = Instant.parse("2026-03-03T22:00:00Z");
        Instant news = Instant.parse("2026-03-04T10:00:00Z");
        OutletIngestApp.FieldChoice c = OutletIngestApp.mergePublishedAt(
                extractor,
                null,
                news,
                "https://example.com/2026/03/04/story",
                target
        );
        assertEquals(news, c.valueInstant());
        assertEquals("newsapi", c.source());
    }

    @Test
    void mergeImageFallsBackWhenExtractorLooksLikeLogo() {
        OutletIngestApp.FieldChoice c = OutletIngestApp.mergeImageUrl(
                "https://site.com/assets/logo.png",
                "https://site.com/feed-image.jpg",
                "https://site.com/newsapi-image.jpg"
        );
        assertEquals("https://site.com/newsapi-image.jpg", c.valueString());
        assertEquals("newsapi", c.source());
    }

    @Test
    void mergeContentUsesNewsApiWhenExtractorTooShort() {
        OutletIngestApp.FieldChoice c = OutletIngestApp.mergeContent(
                "Short body",
                "Feed short description",
                "This is a longer NewsAPI content body intended to pass the minimum threshold because it contains substantially more than one hundred twenty characters and should be selected."
        );
        assertEquals("newsapi", c.source());
        assertNotNull(c.valueString());
    }

    @Test
    void mergeFieldsBuildsProvenanceAndConfidence() {
        OutletArticle extracted = new OutletArticle(
                "ap",
                "https://example.com/story",
                "Home",
                null,
                "tiny",
                "https://example.com/logo.png",
                Instant.parse("2026-03-04T12:00:00Z")
        );
        FeedItem feed = new FeedItem(
                "https://example.com/story",
                "Feed Headline",
                Instant.parse("2026-03-04T11:00:00Z"),
                "Feed description text is present and can be used.",
                "https://example.com/feed.jpg"
        );
        NewsApiClient.NewsArticle news = new NewsApiClient.NewsArticle(
                "ap",
                "https://example.com/story",
                "NewsAPI Headline",
                Instant.parse("2026-03-04T10:00:00Z"),
                "https://example.com/news.jpg",
                "News content body with enough words to be useful and exceed thresholds for balanced merge behavior in tests. "
                        + "This additional sentence ensures the length clears the NewsAPI minimum so content source should be newsapi."
        );

        OutletIngestApp.MergedFields merged = OutletIngestApp.mergeFields(
                "https://example.com/story",
                extracted,
                feed,
                news,
                LocalDate.of(2026, 3, 4)
        );
        assertNotNull(merged);
        assertEquals("newsapi", merged.titleSource());
        assertEquals("newsapi", merged.imageSource());
        assertEquals("newsapi", merged.contentSource());
        assertEquals("newsapi", merged.publishedAtSource());
        assertEquals("medium", merged.metadataConfidence());
    }
}
