package com.baseline.ingest;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class SourceRegistry {
    private SourceRegistry() {}

    public enum Source {
        REUTERS("reuters", Set.of("reuters.com"),
                List.of(
                        // Reuters RSS (commonly available)
                        "https://feeds.reuters.com/Reuters/worldNews",
                        "https://feeds.reuters.com/reuters/businessNews",
                        "https://feeds.reuters.com/reuters/technologyNews"
                ),
                List.of(
                        // Reuters sitemap index (fallback when feeds/sections are blocked)
                        "https://www.reuters.com/arc/outboundfeeds/news-sitemap-index/?outputType=xml",
                        "https://www.reuters.com/arc/outboundfeeds/sitemap-index/?outputType=xml",
                        "https://www.reuters.com/world/",
                        "https://www.reuters.com/business/",
                        "https://www.reuters.com/technology/"
                )),
        BBC("bbc", Set.of("bbc.com", "bbc.co.uk"),
                List.of(
                        // BBC News RSS feeds (common/public)
                        "https://feeds.bbci.co.uk/news/rss.xml",
                        "https://feeds.bbci.co.uk/news/world/rss.xml"
                ),
                List.of(
                        "https://www.bbc.com/news",
                        "https://www.bbc.com/news/world"
                )),
        NPR("npr", Set.of("npr.org"),
                List.of(
                        // NPR News RSS (common)
                        "https://feeds.npr.org/1001/rss.xml",
                        "https://www.npr.org/rss/rss.php?id=1001"
                ),
                List.of(
                        "https://www.npr.org/sections/news/",
                        "https://www.npr.org/"
                )),
        AP("ap", Set.of("apnews.com"),
                List.of(
                        // AP does not guarantee public RSS; we try index pages
                        "https://apnews.com/"
                ),
                List.of(
                        "https://apnews.com/hub/world-news",
                        "https://apnews.com/hub/us-news",
                        "https://apnews.com/"
                )),
        BLOOMBERG("bloomberg", Set.of("bloomberg.com"),
                List.of(
                        // Bloomberg public feeds can vary by region/paywall; index fallback is primary
                        "https://www.bloomberg.com/"
                ),
                List.of(
                        "https://www.bloomberg.com/",
                        "https://www.bloomberg.com/markets",
                        "https://www.bloomberg.com/politics",
                        "https://www.bloomberg.com/technology"
                )),
        GUARDIAN("guardian", Set.of("theguardian.com"),
                List.of(
                        "https://www.theguardian.com/world/rss",
                        "https://www.theguardian.com/us/rss",
                        "https://www.theguardian.com/politics/rss"
                ),
                List.of(
                        "https://www.theguardian.com/international",
                        "https://www.theguardian.com/world",
                        "https://www.theguardian.com/us-news"
                )),
        FRANCE24("france24", Set.of("france24.com"),
                List.of(
                        "https://www.france24.com/en/rss",
                        "https://www.france24.com/en/europe/rss",
                        "https://www.france24.com/en/middle-east/rss"
                ),
                List.of(
                        "https://www.france24.com/en/",
                        "https://www.france24.com/en/europe/",
                        "https://www.france24.com/en/france/",
                        "https://www.france24.com/en/live-news/"
                )),
        PROPUBLICA("propublica", Set.of("propublica.org"),
                List.of(
                        "https://www.propublica.org/feeds/propublica/main",
                        "https://www.propublica.org/feeds/propublica/articles"
                ),
                List.of(
                        "https://www.propublica.org/",
                        "https://www.propublica.org/latest"
                )),
        CFR("cfr", Set.of("cfr.org"),
                List.of(
                        "https://www.cfr.org/rss-feeds/all"
                ),
                List.of(
                        "https://www.cfr.org/",
                        "https://www.cfr.org/global-conflict-tracker",
                        "https://www.cfr.org/world",
                        "https://www.cfr.org/blog",
                        "https://www.cfr.org/in-brief"
                )),
        FINANCIAL_TIMES("ft", Set.of("ft.com"),
                List.of(
                        "https://www.ft.com/rss/home"
                ),
                List.of(
                        "https://www.ft.com/",
                        "https://www.ft.com/world",
                        "https://www.ft.com/markets"
                ));

        public final String id;
        public final Set<String> hosts;
        public final List<String> feedUrls;
        public final List<String> indexUrls;

        Source(String id, Set<String> hosts, List<String> feedUrls, List<String> indexUrls) {
            this.id = id;
            this.hosts = hosts;
            this.feedUrls = feedUrls;
            this.indexUrls = indexUrls;
        }
    }

    public static Source fromId(String id) {
        if (id == null) return null;
        String key = id.trim().toLowerCase(Locale.ROOT);
        for (Source s : Source.values()) {
            if (s.id.equals(key)) return s;
        }
        return null;
    }

    public static boolean isAllowedUrl(Source source, String url) {
        if (source == null || url == null || url.isBlank()) return false;
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            for (String allowed : source.hosts) {
                if (h.equals(allowed) || h.endsWith("." + allowed)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
