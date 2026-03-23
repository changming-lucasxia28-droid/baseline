package com.baseline.ingest;

import java.time.Instant;

public record OutletArticle(
        String source,
        String url,
        String title,
        Instant publishedAt,
        String content,
        String imageUrl,
        Instant fetchedAt,
        String titleSource,
        String publishedAtSource,
        String imageSource,
        String contentSource,
        String metadataConfidence,
        String metadataNotes
) {
    public OutletArticle(
            String source,
            String url,
            String title,
            Instant publishedAt,
            String content,
            String imageUrl,
            Instant fetchedAt
    ) {
        this(source, url, title, publishedAt, content, imageUrl, fetchedAt, null, null, null, null, null, null);
    }
}
