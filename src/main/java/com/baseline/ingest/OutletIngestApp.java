package com.baseline.ingest;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class OutletIngestApp {
    private static final Pattern URL_DATE_SLASH = Pattern.compile("/(20\\d{2})/(\\d{2})/(\\d{2})(?:/|$)");
    private static final Pattern URL_DATE_DASH = Pattern.compile("(20\\d{2})-(\\d{2})-(\\d{2})");
    private static final Pattern URL_DATE_COMPACT = Pattern.compile("(?:^|[^0-9])(20\\d{2})(\\d{2})(\\d{2})(?:[^0-9]|$)");
    private static final Pattern WEAK_TITLE = Pattern.compile(
            "(?i)^(home|subscribe|login|sign\\s*in|live\\s*updates?|latest|news|article|story)$|.*\\b(subscribe|login|sign\\s*in|live\\s*updates?)\\b.*"
    );
    private static final Pattern WEAK_IMAGE_HINT = Pattern.compile("(?i)(logo|icon|avatar|sprite|favicon|placeholder|pixel)");

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            usageAndExit("Missing required output directory.");
        }

        String outputDir = null;
        LocalDate date = LocalDate.now(ZoneId.systemDefault());
        int maxPerSource = 200;
        boolean debug = false;
        Set<SourceRegistry.Source> sources = new LinkedHashSet<>(List.of(
                SourceRegistry.Source.BBC,
                SourceRegistry.Source.NPR,
                SourceRegistry.Source.AP,
                SourceRegistry.Source.BLOOMBERG,
                SourceRegistry.Source.GUARDIAN,
                SourceRegistry.Source.FRANCE24,
                SourceRegistry.Source.PROPUBLICA,
                SourceRegistry.Source.CFR,
                SourceRegistry.Source.FINANCIAL_TIMES
        ));

        for (String arg : args) {
            if (arg.startsWith("--date=")) {
                date = LocalDate.parse(arg.substring("--date=".length()));
            } else if (arg.startsWith("--max-per-source=")) {
                maxPerSource = parseInt(arg.substring("--max-per-source=".length()), 200);
            } else if (arg.startsWith("--include=")) {
                sources = parseSources(arg.substring("--include=".length()));
            } else if (arg.equals("--debug")) {
                debug = true;
            } else if (arg.startsWith("--")) {
                usageAndExit("Unknown option: " + arg);
            } else if (outputDir == null) {
                outputDir = arg;
            } else {
                usageAndExit("Unexpected extra positional arg: " + arg);
            }
        }

        if (outputDir == null || outputDir.isBlank()) {
            usageAndExit("Missing required output directory.");
        }

        IngestResult result = run(Path.of(outputDir), date, sources, maxPerSource, debug, 0);
        for (SourceRegistry.Source source : sources) {
            Integer count = result.articlesPerSource().getOrDefault(source.id, 0);
            Path outPath = Path.of(outputDir).toAbsolutePath()
                    .resolve("outlets")
                    .resolve(date.toString())
                    .resolve(source.id + ".jsonl");
            System.out.println("Wrote " + count + " articles for " + source.id + " -> " + outPath);
            String err = result.errorsPerSource().get(source.id);
            if (err != null && !err.isBlank()) {
                System.out.println("[" + source.id + "] " + err);
            }
        }
    }

    public static IngestResult run(
            Path outputRoot,
            LocalDate date,
            Set<SourceRegistry.Source> sources,
            int maxPerSource,
            boolean debug,
            int retryPasses
    ) throws Exception {
        return run(outputRoot, date, sources, maxPerSource, debug, retryPasses, null);
    }

    public static IngestResult run(
            Path outputRoot,
            LocalDate date,
            Set<SourceRegistry.Source> sources,
            int maxPerSource,
            boolean debug,
            int retryPasses,
            ProgressListener progressListener
    ) throws Exception {
        Path outRoot = outputRoot.toAbsolutePath();
        if (!Files.exists(outRoot)) {
            Files.createDirectories(outRoot);
        }

        HttpFetcher fetcher = new HttpFetcher();
        RateLimiter limiter = new RateLimiter(1000);
        String newsApiKey = EnvVars.get("NEWS_API_KEY", "NEWSAPI_KEY");
        NewsApiClient newsApiClient = (newsApiKey == null || newsApiKey.isBlank()) ? null : new NewsApiClient(newsApiKey);
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();

        int sourceIndex = 0;
        int sourceTotal = Math.max(1, sources.size());
        for (SourceRegistry.Source source : sources) {
            sourceIndex++;
            if (progressListener != null) {
                progressListener.onSourceStart(source.id, sourceIndex, sourceTotal);
            }
            ArticleExtractor extractor = extractorFor(source);
            List<OutletArticle> articles = List.of();
            Exception lastError = null;
            int attempts = Math.max(1, retryPasses + 1);
            for (int attempt = 1; attempt <= attempts; attempt++) {
                try {
                    articles = ingestSource(source, extractor, fetcher, limiter, newsApiClient, date, maxPerSource, debug);
                    if (!articles.isEmpty() || attempt == attempts) {
                        break;
                    }
                } catch (Exception e) {
                    lastError = e;
                    if (attempt == attempts) break;
                }
                if (attempt < attempts) {
                    long sleepMs = attempt == 1 ? 2000L : 5000L;
                    Thread.sleep(sleepMs);
                }
            }

            Path outPath = outRoot
                    .resolve("outlets")
                    .resolve(date.toString())
                    .resolve(source.id + ".jsonl");
            JsonlWriter.write(outPath, articles);
            counts.put(source.id, articles.size());
            if (lastError != null) {
                String msg = lastError.getMessage() == null ? lastError.getClass().getSimpleName() : lastError.getMessage();
                errors.put(source.id, msg);
            }
            if (progressListener != null) {
                progressListener.onSourceComplete(source.id, sourceIndex, sourceTotal, articles.size(), lastError);
            }
        }

        return new IngestResult(date, counts, errors);
    }

    private static List<OutletArticle> ingestSource(
            SourceRegistry.Source source,
            ArticleExtractor extractor,
            HttpFetcher fetcher,
            RateLimiter limiter,
            NewsApiClient newsApiClient,
            LocalDate targetDate,
            int maxPerSource,
            boolean debug
    ) throws Exception {
        Set<String> urls = new LinkedHashSet<>();
        Map<String, Instant> feedPublishedAtByUrl = new LinkedHashMap<>();
        Map<String, FeedItem> feedItemByUrl = new LinkedHashMap<>();
        Map<String, NewsApiClient.NewsArticle> newsApiByUrl = new LinkedHashMap<>();

        if (newsApiClient != null) {
            try {
                List<NewsApiClient.NewsArticle> apiArticles = newsApiClient.fetchForSource(source.id, targetDate, maxPerSource);
                for (NewsApiClient.NewsArticle a : apiArticles) {
                    if (a == null || a.url() == null || a.url().isBlank()) continue;
                    if (!SourceRegistry.isAllowedUrl(source, a.url())) continue;
                    if (!matchesTargetDate(a.publishedAt(), a.url(), targetDate)) continue;
                    urls.add(a.url());
                    feedPublishedAtByUrl.putIfAbsent(a.url(), a.publishedAt());
                    newsApiByUrl.putIfAbsent(a.url(), a);
                }
                if (debug) {
                    System.out.println("[" + source.id + "] newsapi -> " + apiArticles.size() + " items (" + urls.size() + " kept)");
                }
            } catch (Exception e) {
                if (debug) {
                    String msg = e.getMessage();
                    System.out.println("[" + source.id + "] newsapi error -> " + e.getClass().getSimpleName() + (msg == null ? "" : (": " + msg)));
                }
            }
        }

        for (String feedUrl : source.feedUrls) {
            try {
                limiter.acquire(source.id);
                String xml = fetcher.get(feedUrl);
                List<FeedItem> items = FeedParser.parse(xml);
                if (debug) {
                    System.out.println("[" + source.id + "] feed " + feedUrl + " -> " + items.size() + " items");
                }
                for (FeedItem item : items) {
                    if (item == null || item.url() == null) continue;
                    if (SourceRegistry.isAllowedUrl(source, item.url())) {
                        if (matchesTargetDate(item.publishedAt(), item.url(), targetDate)) {
                            urls.add(item.url());
                            feedPublishedAtByUrl.putIfAbsent(item.url(), item.publishedAt());
                            feedItemByUrl.putIfAbsent(item.url(), item);
                        }
                    }
                }
            } catch (Exception ignored) {
                if (debug) {
                    String msg = ignored.getMessage();
                    System.out.println("[" + source.id + "] feed error " + feedUrl + " -> " + ignored.getClass().getSimpleName() + (msg == null ? "" : (": " + msg)));
                }
            }
        }

        if (urls.isEmpty()) {
            for (String indexUrl : source.indexUrls) {
                try {
                    limiter.acquire(source.id);
                    String html = fetcher.get(indexUrl);
                    Set<String> found;
                    if (SitemapParser.looksLikeXml(html) && indexUrl.contains("sitemap")) {
                        found = extractLinksFromSitemap(source, html, indexUrl, fetcher, limiter, maxPerSource, debug);
                    } else {
                        found = extractLinksFromIndex(source, html, indexUrl);
                    }
                    if (debug) {
                        System.out.println("[" + source.id + "] index " + indexUrl + " -> " + found.size() + " urls");
                    }
                    urls.addAll(found);
                } catch (Exception ignored) {
                    if (debug) {
                        String msg = ignored.getMessage();
                        System.out.println("[" + source.id + "] index error " + indexUrl + " -> " + ignored.getClass().getSimpleName() + (msg == null ? "" : (": " + msg)));
                    }
                }
            }
        }

        List<OutletArticle> out = new ArrayList<>();
        int count = 0;
        MergeStats stats = new MergeStats();
        for (String url : urls) {
            if (count >= maxPerSource) break;
            FeedItem feedItem = feedItemByUrl.get(url);
            NewsApiClient.NewsArticle newsApi = newsApiByUrl.get(url);
            OutletArticle extracted = null;
            boolean extractedAttempted = false;
            try {
                limiter.acquire(source.id);
                String html = fetcher.get(url);
                extractedAttempted = true;
                extracted = extractor.extract(url, html);
            } catch (Exception ignored) {
                if (debug) {
                    String msg = ignored.getMessage();
                    System.out.println("[" + source.id + "] article error " + url + " -> " + ignored.getClass().getSimpleName() + (msg == null ? "" : (": " + msg)));
                }
            }

            MergedFields merged = mergeFields(url, extracted, feedItem, newsApi, targetDate);
            if (merged == null) continue;
            if (!matchesTargetDate(merged.publishedAt(), merged.url(), targetDate)) continue;
            OutletArticle article = new OutletArticle(
                    source.id,
                    merged.url(),
                    merged.title(),
                    merged.publishedAt(),
                    merged.content(),
                    merged.imageUrl(),
                    merged.fetchedAt(),
                    merged.titleSource(),
                    merged.publishedAtSource(),
                    merged.imageSource(),
                    merged.contentSource(),
                    merged.metadataConfidence(),
                    merged.metadataNotes()
            );
            out.add(article);
            count++;
            stats.record(extractedAttempted, extracted, article);
        }

        if (debug) {
            System.out.println("[" + source.id + "] merge summary -> " + stats.summary());
        }
        return out;
    }

    static MergedFields mergeFields(
            String requestedUrl,
            OutletArticle extracted,
            FeedItem feedItem,
            NewsApiClient.NewsArticle newsApi,
            LocalDate targetDate
    ) {
        String url = firstNonBlank(
                extracted == null ? null : extracted.url(),
                newsApi == null ? null : newsApi.url(),
                feedItem == null ? null : feedItem.url(),
                requestedUrl
        );
        if (url == null || url.isBlank()) return null;

        FieldChoice title = mergeTitle(
                extracted == null ? null : extracted.title(),
                feedItem == null ? null : feedItem.title(),
                newsApi == null ? null : newsApi.title()
        );
        FieldChoice published = mergePublishedAt(
                extracted == null ? null : extracted.publishedAt(),
                feedItem == null ? null : feedItem.publishedAt(),
                newsApi == null ? null : newsApi.publishedAt(),
                url,
                targetDate
        );
        FieldChoice image = mergeImageUrl(
                extracted == null ? null : extracted.imageUrl(),
                feedItem == null ? null : feedItem.imageUrl(),
                newsApi == null ? null : newsApi.imageUrl()
        );
        FieldChoice content = mergeContent(
                extracted == null ? null : extracted.content(),
                feedItem == null ? null : feedItem.description(),
                newsApi == null ? null : newsApi.content()
        );
        Instant fetchedAt = extracted != null && extracted.fetchedAt() != null ? extracted.fetchedAt() : Instant.now();
        String confidence = computeMetadataConfidence(published.valueInstant(), title.valueString(), image.valueString(), content.valueString(),
                title.source(), published.source(), image.source(), content.source(), url, targetDate);
        String notes = "title=" + title.source() + ",date=" + published.source() + ",image=" + image.source() + ",content=" + content.source();

        if (isBlank(title.valueString()) && isBlank(content.valueString()) && isBlank(image.valueString()) && published.valueInstant() == null) {
            return null;
        }
        return new MergedFields(
                url.trim(),
                nullIfBlank(title.valueString()),
                published.valueInstant(),
                nullIfBlank(content.valueString()),
                nullIfBlank(image.valueString()),
                fetchedAt,
                title.source(),
                published.source(),
                image.source(),
                content.source(),
                confidence,
                notes
        );
    }

    static FieldChoice mergeTitle(String extractorTitle, String feedTitle, String newsApiTitle) {
        String extractor = nullIfBlank(extractorTitle);
        String feed = nullIfBlank(feedTitle);
        String news = nullIfBlank(newsApiTitle);
        if (!isWeakTitle(extractor)) return FieldChoice.string(extractor, "extractor");
        if (!isBlank(news)) return FieldChoice.string(news, "newsapi");
        if (!isBlank(feed)) return FieldChoice.string(feed, "feed");
        return FieldChoice.string(extractor, isBlank(extractor) ? "none" : "extractor");
    }

    static FieldChoice mergePublishedAt(Instant extractor, Instant feed, Instant newsApi, String url, LocalDate targetDate) {
        if (targetDate == null) {
            if (extractor != null) return FieldChoice.instant(extractor, "extractor");
            if (newsApi != null) return FieldChoice.instant(newsApi, "newsapi");
            if (feed != null) return FieldChoice.instant(feed, "feed");
            return FieldChoice.instant(null, "none");
        }
        if (matchesTargetDate(extractor, url, targetDate)) return FieldChoice.instant(extractor, "extractor");
        if (matchesTargetDate(newsApi, url, targetDate)) return FieldChoice.instant(newsApi, "newsapi");
        if (matchesTargetDate(feed, url, targetDate)) return FieldChoice.instant(feed, "feed");
        return FieldChoice.instant(null, "none");
    }

    static FieldChoice mergeImageUrl(String extractorImage, String feedImage, String newsApiImage) {
        String extractor = validImageUrl(extractorImage) ? extractorImage.trim() : null;
        String news = validImageUrl(newsApiImage) ? newsApiImage.trim() : null;
        String feed = validImageUrl(feedImage) ? feedImage.trim() : null;
        if (!isBlank(extractor)) return FieldChoice.string(extractor, "extractor");
        if (!isBlank(news)) return FieldChoice.string(news, "newsapi");
        if (!isBlank(feed)) return FieldChoice.string(feed, "feed");
        return FieldChoice.string(null, "none");
    }

    static FieldChoice mergeContent(String extractorContent, String feedContent, String newsApiContent) {
        String extractor = normalizeContentPreserveParagraphs(extractorContent);
        String feed = normalizeContentPreserveParagraphs(feedContent);
        String news = normalizeContentPreserveParagraphs(newsApiContent);

        if (extractor != null && extractor.length() >= 280) return FieldChoice.string(extractor, "extractor");
        if (news != null && news.length() >= 120) return FieldChoice.string(news, "newsapi");
        if (feed != null && feed.length() >= 80) return FieldChoice.string(feed, "feed");
        if (extractor != null) return FieldChoice.string(extractor, "extractor");
        if (news != null) return FieldChoice.string(news, "newsapi");
        if (feed != null) return FieldChoice.string(feed, "feed");
        return FieldChoice.string(null, "none");
    }

    static String computeMetadataConfidence(
            Instant publishedAt,
            String title,
            String imageUrl,
            String content,
            String titleSource,
            String dateSource,
            String imageSource,
            String contentSource,
            String url,
            LocalDate targetDate
    ) {
        int nonNewsApi = 0;
        if (isExtractorOrFeed(titleSource)) nonNewsApi++;
        if (isExtractorOrFeed(dateSource)) nonNewsApi++;
        if (isExtractorOrFeed(imageSource)) nonNewsApi++;
        if (isExtractorOrFeed(contentSource)) nonNewsApi++;
        boolean dateValidated = matchesTargetDate(publishedAt, url, targetDate);
        int contentLen = cleanContent(content) == null ? 0 : cleanContent(content).length();
        if (nonNewsApi >= 3 && dateValidated && contentLen >= 120) return "high";
        if (publishedAt != null && !isBlank(title) && (contentLen >= 80 || !isBlank(imageUrl))) return "medium";
        return "low";
    }

    private static boolean isExtractorOrFeed(String source) {
        if (source == null) return false;
        String s = source.trim().toLowerCase(Locale.ROOT);
        return "extractor".equals(s) || "feed".equals(s);
    }

    private static boolean isWeakTitle(String title) {
        if (isBlank(title)) return true;
        String t = title.trim();
        if (t.length() < 20) return true;
        if (WEAK_TITLE.matcher(t).matches()) return true;
        return t.split("\\s+").length <= 2;
    }

    private static boolean validImageUrl(String url) {
        if (isBlank(url)) return false;
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return false;
        return !WEAK_IMAGE_HINT.matcher(u).find();
    }

    private static String cleanContent(String raw) {
        if (isBlank(raw)) return null;
        String cleaned = raw.trim().replaceAll("\\s+", " ");
        return cleaned.isBlank() ? null : cleaned;
    }

    private static String normalizeContentPreserveParagraphs(String raw) {
        if (isBlank(raw)) return null;
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] parts = normalized.split("\\n\\s*\\n");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part == null) continue;
            String p = part.trim().replaceAll("[ \\t]+", " ");
            if (p.isBlank()) continue;
            if (out.length() > 0) out.append("\n\n");
            out.append(p);
        }
        if (out.length() > 0) return out.toString();
        return cleanContent(raw);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String value : values) {
            if (!isBlank(value)) return value.trim();
        }
        return null;
    }

    private static String nullIfBlank(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    static boolean matchesTargetDate(Instant publishedAt, String url, LocalDate targetDate) {
        if (targetDate == null) return true;
        if (publishedAt != null) {
            LocalDate pubDate = LocalDate.ofInstant(publishedAt, ZoneId.systemDefault());
            return targetDate.equals(pubDate);
        }
        LocalDate urlDate = dateFromUrl(url);
        return targetDate.equals(urlDate);
    }

    static LocalDate dateFromUrl(String url) {
        if (url == null || url.isBlank()) return null;
        Matcher slash = URL_DATE_SLASH.matcher(url);
        if (slash.find()) {
            try {
                int y = Integer.parseInt(slash.group(1));
                int m = Integer.parseInt(slash.group(2));
                int d = Integer.parseInt(slash.group(3));
                return LocalDate.of(y, m, d);
            } catch (Exception ignored) {
            }
        }
        Matcher dash = URL_DATE_DASH.matcher(url);
        if (dash.find()) {
            try {
                int y = Integer.parseInt(dash.group(1));
                int m = Integer.parseInt(dash.group(2));
                int d = Integer.parseInt(dash.group(3));
                return LocalDate.of(y, m, d);
            } catch (Exception ignored) {
            }
        }
        Matcher compact = URL_DATE_COMPACT.matcher(url);
        if (compact.find()) {
            try {
                int y = Integer.parseInt(compact.group(1));
                int m = Integer.parseInt(compact.group(2));
                int d = Integer.parseInt(compact.group(3));
                return LocalDate.of(y, m, d);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static Set<String> extractLinksFromIndex(SourceRegistry.Source source, String html, String baseUrl) {
        Set<String> out = new LinkedHashSet<>();
        if (html == null || html.isBlank()) return out;
        Document doc = Jsoup.parse(html, baseUrl);
        Elements links = doc.select("a[href]");
        for (Element a : links) {
            String href = a.absUrl("href");
            if (href == null || href.isBlank()) continue;
            if (!SourceRegistry.isAllowedUrl(source, href)) continue;
            out.add(href);
        }
        return out;
    }

    private static Set<String> extractLinksFromSitemap(
            SourceRegistry.Source source,
            String xml,
            String baseUrl,
            HttpFetcher fetcher,
            RateLimiter limiter,
            int maxPerSource,
            boolean debug
    ) throws Exception {
        Set<String> out = new LinkedHashSet<>();
        List<String> locs = SitemapParser.parseUrls(xml);
        if (locs.isEmpty()) return out;

        for (String loc : locs) {
            if (out.size() >= maxPerSource) break;
            if (loc == null || loc.isBlank()) continue;

            if (loc.endsWith(".xml")) {
                try {
                    limiter.acquire(source.id);
                    String subXml = fetcher.get(loc);
                    List<String> subLocs = SitemapParser.parseUrls(subXml);
                    for (String u : subLocs) {
                        if (out.size() >= maxPerSource) break;
                        if (SourceRegistry.isAllowedUrl(source, u)) out.add(u);
                    }
                    if (debug) {
                        System.out.println("[" + source.id + "] sitemap " + loc + " -> " + subLocs.size() + " urls");
                    }
                } catch (Exception e) {
                    if (debug) {
                        System.out.println("[" + source.id + "] sitemap error " + loc + " -> " + e.getMessage());
                    }
                }
            } else {
                if (SourceRegistry.isAllowedUrl(source, loc)) out.add(loc);
            }
        }
        return out;
    }

    private static ArticleExtractor extractorFor(SourceRegistry.Source source) {
        return switch (source) {
            case REUTERS -> new ReutersExtractor();
            case BBC -> new BbcExtractor();
            case NPR -> new NprExtractor();
            case AP -> new ApExtractor();
            case BLOOMBERG -> new BloombergExtractor();
            case GUARDIAN -> new GuardianExtractor();
            case FRANCE24 -> new France24Extractor();
            case PROPUBLICA -> new PropublicaExtractor();
            case CFR -> new CfrExtractor();
            case FINANCIAL_TIMES -> new FinancialTimesExtractor();
        };
    }

    private static Set<SourceRegistry.Source> parseSources(String raw) {
        Set<SourceRegistry.Source> out = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) return out;
        for (String part : raw.split(",")) {
            String p = part.trim().toLowerCase(Locale.ROOT);
            SourceRegistry.Source s = SourceRegistry.fromId(p);
            if (s != null) out.add(s);
        }
        return out.isEmpty() ? new LinkedHashSet<>(List.of(SourceRegistry.Source.values())) : out;
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static void usageAndExit(String msg) {
        System.out.println("ERROR: " + msg);
        System.out.println("Usage: java ... com.baseline.ingest.OutletIngestApp <outputDir> [--date=YYYY-MM-DD] [--max-per-source=N] [--include=bbc,npr,ap,bloomberg,guardian,france24,propublica,cfr,ft] [--debug]");
        System.exit(1);
    }

    public record IngestResult(
            LocalDate date,
            Map<String, Integer> articlesPerSource,
            Map<String, String> errorsPerSource
    ) {}

    public interface ProgressListener {
        void onSourceStart(String sourceId, int sourceIndex, int sourceTotal);
        void onSourceComplete(String sourceId, int sourceIndex, int sourceTotal, int articleCount, Exception error);
    }

    static record FieldChoice(String valueString, Instant valueInstant, String source) {
        static FieldChoice string(String value, String source) {
            return new FieldChoice(value, null, source);
        }
        static FieldChoice instant(Instant value, String source) {
            return new FieldChoice(null, value, source);
        }
    }

    static record MergedFields(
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
    ) {}

    private static final class MergeStats {
        private int total = 0;
        private int beforeTitle = 0;
        private int beforeDate = 0;
        private int beforeImage = 0;
        private int beforeContent = 0;
        private int afterTitle = 0;
        private int afterDate = 0;
        private int afterImage = 0;
        private int afterContent = 0;
        private int titleFromNewsApi = 0;
        private int dateFromNewsApi = 0;
        private int imageFromNewsApi = 0;
        private int contentFromNewsApi = 0;

        private void record(boolean extractedAttempted, OutletArticle extracted, OutletArticle merged) {
            total++;
            if (extractedAttempted && extracted != null) {
                if (!isBlank(extracted.title())) beforeTitle++;
                if (extracted.publishedAt() != null) beforeDate++;
                if (!isBlank(extracted.imageUrl())) beforeImage++;
                if (!isBlank(extracted.content())) beforeContent++;
            }
            if (!isBlank(merged.title())) afterTitle++;
            if (merged.publishedAt() != null) afterDate++;
            if (!isBlank(merged.imageUrl())) afterImage++;
            if (!isBlank(merged.content())) afterContent++;
            if ("newsapi".equalsIgnoreCase(merged.titleSource())) titleFromNewsApi++;
            if ("newsapi".equalsIgnoreCase(merged.publishedAtSource())) dateFromNewsApi++;
            if ("newsapi".equalsIgnoreCase(merged.imageSource())) imageFromNewsApi++;
            if ("newsapi".equalsIgnoreCase(merged.contentSource())) contentFromNewsApi++;
        }

        private String summary() {
            if (total <= 0) return "no merged items";
            return "rows=" + total
                    + " | fields before t/d/i/c=" + beforeTitle + "/" + beforeDate + "/" + beforeImage + "/" + beforeContent
                    + " -> after " + afterTitle + "/" + afterDate + "/" + afterImage + "/" + afterContent
                    + " | newsapi usage t/d/i/c="
                    + pct(titleFromNewsApi) + "/" + pct(dateFromNewsApi) + "/" + pct(imageFromNewsApi) + "/" + pct(contentFromNewsApi);
        }

        private String pct(int value) {
            int p = (int) Math.round((100.0 * value) / Math.max(1, total));
            return p + "%";
        }
    }
}
