package com.baseline.gdelt;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class GdeltTopicsService {
    public static final String INDEX_URL = "http://data.gdeltproject.org/events/index.html";
    private static final String EVENTS_BASE_URL = "http://data.gdeltproject.org/events/";
    private static final Pattern ZIP_NAME_PATTERN = Pattern.compile("(\\d{8}(?:\\d{6})?\\.export\\.csv\\.zip)", Pattern.CASE_INSENSITIVE);
    private static final Set<String> STOPWORDS;
    static {
        Set<String> s = new java.util.HashSet<>();
        java.util.Collections.addAll(s,
            // URL / technical
            "www", "http", "https", "com", "org", "net", "edu", "gov",
            "html", "htm", "php", "aspx", "index", "home", "default", "page", "site",
            // Media / content types
            "news", "article", "articles", "story", "stories", "post", "posts", "blog", "press", "media",
            "breaking", "exclusive", "feature", "opinion", "editorial", "column", "review", "analysis",
            "live", "video", "watch", "photo", "photos", "image", "images", "gallery", "podcast",
            "latest", "update", "updates", "alert", "report", "reports", "coverage", "wire",
            // Common English stopwords
            "the", "and", "for", "with", "from", "that", "this", "into", "over", "after", "amid",
            "says", "said", "say", "new", "about", "than", "more", "also", "both", "even", "still",
            "just", "only", "much", "many", "some", "most", "well", "back", "long", "full", "high",
            "less", "next", "good", "great", "major", "small", "large", "first", "last", "here",
            "where", "when", "what", "which", "while", "then", "they", "them", "have", "been",
            "will", "would", "could", "should", "their", "there", "these", "those", "were", "each",
            // Geographic generics
            "world", "global", "international", "national", "local", "regional", "state", "city",
            "town", "village", "county", "district", "area", "region", "zone",
            // Institutional generics
            "government", "authorities", "official", "officials", "minister", "secretary",
            "leader", "leaders", "director", "head", "chief", "member", "members", "staff",
            "police", "court", "army", "force", "forces", "military", "troops", "soldiers", "officers",
            "group", "groups", "team", "teams", "party", "parties", "union",
            // People generics
            "people", "person", "public", "community", "family", "children", "women", "workers",
            "residents", "citizens", "voters",
            // Temporal
            "today", "week", "month", "year", "daily", "weekly", "monthly", "annual", "season",
            "time", "morning", "evening", "night", "weekend",
            // Generic action words common in URL slugs
            "plan", "plans", "deal", "deals", "talk", "talks", "vote", "votes",
            "make", "made", "work", "works", "open", "close", "face", "hold", "move",
            "find", "help", "know", "need", "want", "read", "share", "click", "show",
            // Prepositions / conjunctions that survive the 4-char filter
            "across", "inside", "outside", "under", "above", "below", "between", "among",
            "before", "during", "since", "until", "despite", "following", "against",
            "without", "within", "through", "including", "according"
        );
        STOPWORDS = java.util.Collections.unmodifiableSet(s);
    }

    private final HttpClient http;

    public GdeltTopicsService() {
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public GdeltTopicsReport fetchAndAnalyzeLatest(Path dataRoot, int maxRows) throws Exception {
        String html = getString(INDEX_URL);
        String latestName = extractLatestZipName(html);
        if (latestName == null) {
            throw new IOException("Unable to find any .export.CSV.zip file on GDELT index.");
        }

        Path base = dataRoot.resolve("gdelt");
        Path zipDir = base.resolve("zip");
        Path extractedDir = base.resolve("extracted");
        Files.createDirectories(zipDir);
        Files.createDirectories(extractedDir);

        Path zipFile = zipDir.resolve(latestName);
        if (!Files.exists(zipFile) || Files.size(zipFile) == 0L) {
            downloadTo(EVENTS_BASE_URL + latestName, zipFile);
        }

        Path extracted = extractedDir.resolve(latestName.replace(".zip", ""));
        if (!Files.exists(extracted) || Files.size(extracted) == 0L) {
            unzipFirstCsv(zipFile, extracted);
        }

        return analyzeExtracted(extracted, maxRows);
    }

    static String extractLatestZipName(String indexHtml) {
        if (indexHtml == null || indexHtml.isBlank()) return null;
        Matcher m = ZIP_NAME_PATTERN.matcher(indexHtml);
        String latest = null;
        while (m.find()) {
            String name = m.group(1);
            if (latest == null || name.compareTo(latest) > 0) {
                latest = name;
            }
        }
        return latest;
    }

    static GdeltTopicsReport analyzeExtracted(Path extractedFile, int maxRows) throws IOException {
        Map<String, Integer> topicCounts = new LinkedHashMap<>();
        Map<String, Integer> domainCounts = new LinkedHashMap<>();
        Map<String, LocationAccumulator> locations = new LinkedHashMap<>();
        List<String> sampleUrls = new ArrayList<>();
        long scanned = 0;
        long urls = 0;

        try (BufferedReader br = Files.newBufferedReader(extractedFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                scanned++;
                if (maxRows > 0 && scanned > maxRows) break;
                GdeltEventsReader.GdeltEventRow row = GdeltEventsReader.parseRow(line);
                String url = row.url();
                if (url == null || url.isBlank()) continue;
                urls++;
                if (sampleUrls.size() < 10) sampleUrls.add(url);

                String host = hostFromUrl(url);
                if (host != null) domainCounts.merge(host, 1, Integer::sum);

                Set<String> tokens = tokensFromUrl(url);
                for (String t : tokens) {
                    topicCounts.merge(t, 1, Integer::sum);
                }
                mergeLocation(locations, row.geo(), tokens);
            }
        }

        return new GdeltTopicsReport(
                extractedFile.getFileName().toString(),
                scanned,
                urls,
                topN(topicCounts, 15),
                topN(domainCounts, 10),
                sampleUrls,
                topLocations(locations, 220)
        );
    }

    private String getString(String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0")
                .GET()
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("HTTP " + res.statusCode() + " for " + url);
        }
        return res.body();
    }

    private void downloadTo(String url, Path out) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "Mozilla/5.0")
                .GET()
                .build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("HTTP " + res.statusCode() + " for " + url);
        }
        try (InputStream in = res.body()) {
            Files.copy(in, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void unzipFirstCsv(Path zipFile, Path outCsv) throws IOException {
        try (InputStream in = Files.newInputStream(zipFile);
             ZipInputStream zis = new ZipInputStream(in, StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String n = entry.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".csv") || n.endsWith(".tsv")) {
                    Files.copy(zis, outCsv, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
        }
        throw new IOException("No CSV entry found in zip: " + zipFile);
    }

    static String hostFromUrl(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (host == null || host.isBlank()) return null;
            String h = host.toLowerCase(Locale.ROOT);
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return null;
        }
    }

    static Set<String> tokensFromUrl(String url) {
        if (url == null || url.isBlank()) return Set.of();
        String lower = url.toLowerCase(Locale.ROOT);
        int idxScheme = lower.indexOf("://");
        String withoutScheme = idxScheme >= 0 ? lower.substring(idxScheme + 3) : lower;
        int slash = withoutScheme.indexOf('/');
        String pathish = slash >= 0 ? withoutScheme.substring(slash + 1) : "";
        String normalized = pathish.replace('-', ' ').replace('_', ' ').replace('/', ' ').replace('.', ' ');
        String[] raw = normalized.split("\\s+");
        Set<String> out = new LinkedHashSet<>();
        for (String token : raw) {
            String t = token.replaceAll("[^a-z0-9]", "").trim();
            if (t.length() < 4) continue;
            if (t.matches("\\d+")) continue;
            if (STOPWORDS.contains(t)) continue;
            out.add(t);
        }
        return out;
    }

    private static List<TopicCount> topN(Map<String, Integer> counts, int n) {
        return counts.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .limit(Math.max(1, n))
                .map(e -> new TopicCount(e.getKey(), e.getValue()))
                .toList();
    }

    private static void mergeLocation(Map<String, LocationAccumulator> locations, GdeltEventsReader.GdeltGeo geo, Set<String> tokens) {
        if (geo == null) return;
        double lat = geo.lat();
        double lon = geo.lon();
        String place = normalizePlace(geo.place());
        String cc = safe(geo.countryCode()).toUpperCase(Locale.ROOT);
        String key = place.toLowerCase(Locale.ROOT) + "|" + cc + "|" + roundCoord(lat) + "|" + roundCoord(lon);
        LocationAccumulator acc = locations.computeIfAbsent(key, k -> new LocationAccumulator(place, cc, lat, lon));
        acc.rows++;
        for (String token : tokens) {
            if (token == null || token.isBlank()) continue;
            if (STOPWORDS.contains(token)) continue;
            acc.topicCounts.merge(token, 1, Integer::sum);
        }
    }

    private static List<LocationHotspot> topLocations(Map<String, LocationAccumulator> locations, int limit) {
        return locations.values().stream()
                .filter(acc -> acc.rows >= 2)
                .sorted((a, b) -> Integer.compare(b.rows, a.rows))
                .limit(Math.max(1, limit))
                .map(acc -> {
                    TopicCount top = topTopic(acc.topicCounts);
                    return new LocationHotspot(
                            acc.place,
                            acc.countryCode,
                            acc.lat,
                            acc.lon,
                            acc.rows,
                            top.name(),
                            top.count()
                    );
                })
                .toList();
    }

    private static TopicCount topTopic(Map<String, Integer> counts) {
        if (counts == null || counts.isEmpty()) return new TopicCount("news", 0);
        return counts.entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().length() >= 4)
                .sorted(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(e -> new TopicCount(e.getKey(), e.getValue()))
                .findFirst()
                .orElse(new TopicCount("news", 0));
    }

    private static double roundCoord(double d) {
        return Math.round(d * 10.0) / 10.0;
    }

    private static String normalizePlace(String place) {
        String p = safe(place);
        if (p.isBlank()) return "Unknown";
        return p.length() > 60 ? p.substring(0, 60) : p;
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    public record GdeltTopicsReport(
            String sourceFile,
            long rowsScanned,
            long rowsWithUrl,
            List<TopicCount> topTopics,
            List<TopicCount> topDomains,
            List<String> sampleUrls,
            List<LocationHotspot> topLocations
    ) {}

    public record TopicCount(String name, int count) {}

    public record LocationHotspot(
            String place,
            String countryCode,
            double lat,
            double lon,
            int rows,
            String topTopic,
            int topTopicCount
    ) {}

    private static final class LocationAccumulator {
        private final String place;
        private final String countryCode;
        private final double lat;
        private final double lon;
        private int rows = 0;
        private final Map<String, Integer> topicCounts = new LinkedHashMap<>();

        private LocationAccumulator(String place, String countryCode, double lat, double lon) {
            this.place = place;
            this.countryCode = countryCode;
            this.lat = lat;
            this.lon = lon;
        }
    }
}
