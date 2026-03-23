package com.baseline.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NewsApiClient {
    private static final String BASE_URL = "https://newsapi.org/v2/everything";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter ISO_OFFSET = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final HttpClient http;
    private final String apiKey;

    public NewsApiClient(String apiKey) {
        this.apiKey = apiKey;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public List<NewsArticle> fetchForSource(String sourceId, LocalDate date, int pageSize) throws Exception {
        String newsApiSource = toNewsApiSource(sourceId);
        if (newsApiSource == null) return List.of();

        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime start = date.atStartOfDay(zone);
        ZonedDateTime end = date.plusDays(1).atStartOfDay(zone).minusNanos(1);

        String query = "sources=" + enc(newsApiSource)
                + "&from=" + enc(start.format(ISO_OFFSET))
                + "&to=" + enc(end.format(ISO_OFFSET))
                + "&sortBy=publishedAt"
                + "&language=en"
                + "&pageSize=" + Math.max(1, Math.min(100, pageSize))
                + "&page=1";
        URI uri = URI.create(BASE_URL + "?" + query);

        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(25))
                .header("X-Api-Key", apiKey)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("NewsAPI error " + res.statusCode());
        }
        JsonNode root = MAPPER.readTree(res.body());
        String status = root.path("status").asText();
        if (!"ok".equalsIgnoreCase(status)) {
            String msg = root.path("message").asText();
            throw new IOException("NewsAPI status=" + status + (msg == null || msg.isBlank() ? "" : (": " + msg)));
        }

        List<NewsArticle> out = new ArrayList<>();
        JsonNode articles = root.path("articles");
        if (!articles.isArray()) return out;
        for (JsonNode a : articles) {
            String url = text(a, "url");
            if (url == null || url.isBlank()) continue;
            String title = text(a, "title");
            String imageUrl = text(a, "urlToImage");
            String description = text(a, "description");
            String content = text(a, "content");
            String body = firstNonBlank(content, description);
            String publishedRaw = text(a, "publishedAt");
            var publishedAt = parseInstant(publishedRaw);
            out.add(new NewsArticle(sourceId, url.trim(), trim(title), publishedAt, trim(imageUrl), trim(body)));
        }
        return out;
    }

    private static String toNewsApiSource(String sourceId) {
        if (sourceId == null) return null;
        return switch (sourceId.toLowerCase(Locale.ROOT)) {
            case "bbc" -> "bbc-news";
            case "ap" -> "associated-press";
            case "bloomberg" -> "bloomberg";
            case "guardian" -> "the-guardian-uk";
            case "france24" -> "france24";
            case "propublica" -> "propublica";
            case "ft", "financial-times", "financialtimes" -> "financial-times";
            default -> null;
        };
    }

    private static java.time.Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return java.time.Instant.parse(raw.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String text(JsonNode node, String key) {
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) return null;
        String s = v.asText();
        return s == null || s.isBlank() ? null : s;
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return b;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    public record NewsArticle(
            String sourceId,
            String url,
            String title,
            java.time.Instant publishedAt,
            String imageUrl,
            String content
    ) {}
}
