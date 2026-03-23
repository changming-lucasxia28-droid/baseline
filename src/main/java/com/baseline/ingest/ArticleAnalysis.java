package com.baseline.ingest;

import java.time.Instant;
import java.util.List;

public record ArticleAnalysis(
        String source,
        String url,
        String title,
        Instant publishedAt,
        String imageUrl,
        String summary,
        List<String> topics,
        String sourceTake,
        String biasLabel,
        String biasRationale,
        Double biasScore,
        Double reliabilityScore,
        Instant analyzedAt
) {}
