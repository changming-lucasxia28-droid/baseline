package com.baseline.ingest;

public interface ArticleExtractor {
    OutletArticle extract(String url, String html);
}
