package com.baseline.ingest;

import java.time.Instant;

public record FeedItem(
        String url,
        String title,
        Instant publishedAt,
        String description,
        String imageUrl
) {}
