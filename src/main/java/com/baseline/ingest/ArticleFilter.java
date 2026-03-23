package com.baseline.ingest;

public final class ArticleFilter {
    private ArticleFilter() {}

    public static boolean isArticlePage(OutletArticle a, int minChars, int minParagraphs) {
        if (a == null) return false;
        if (a.title() == null || a.title().isBlank()) return false;
        if (isLikelyHubUrl(a.url())) return false;
        String content = a.content();
        if (content == null || content.isBlank()) return false;
        if (content.length() < minChars) return false;
        int paragraphs = countParagraphs(content);
        if (paragraphs < minParagraphs && content.length() >= Math.max(900, minChars * 3)) {
            return true;
        }
        return paragraphs >= minParagraphs;
    }

    public static int countParagraphs(String content) {
        if (content == null || content.isBlank()) return 0;
        String[] parts = content.split("\\n\\s*\\n");
        int count = 0;
        for (String p : parts) {
            if (p != null && p.trim().length() >= 20) count++;
        }
        return count;
    }

    public static boolean isLikelyHubUrl(String url) {
        if (url == null || url.isBlank()) return true;
        String u = url.toLowerCase();
        return u.contains("/hub/") ||
                u.contains("/newsletters") ||
                u.contains("/projects/") ||
                u.contains("/live") ||
                u.contains("/watch") ||
                u.contains("/video") ||
                u.contains("/videos/") ||
                u.endsWith("/newsletters") ||
                u.endsWith("/news");
    }
}
