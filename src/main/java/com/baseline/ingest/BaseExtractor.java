package com.baseline.ingest;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public class BaseExtractor implements ArticleExtractor {
    protected final String source;

    public BaseExtractor(String source) {
        this.source = source;
    }

    @Override
    public OutletArticle extract(String url, String html) {
        if (html == null || html.isBlank()) return null;
        Document doc = Jsoup.parse(html, url);

        String title = meta(doc, "property", "og:title");
        if (isBlank(title)) title = meta(doc, "name", "twitter:title");
        if (isBlank(title)) title = textOrNull(doc.selectFirst("h1"));
        if (isBlank(title)) title = doc.title();

        Instant publishedAt = parseInstant(meta(doc, "property", "article:published_time"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "name", "date"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "name", "pubdate"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "name", "article:published_time"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "property", "article:modified_time"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "name", "lastmod"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "itemprop", "datePublished"));
        if (publishedAt == null) publishedAt = parseInstant(meta(doc, "itemprop", "dateModified"));
        if (publishedAt == null) {
            Element timeEl = doc.selectFirst("time[datetime]");
            if (timeEl != null) publishedAt = parseInstant(timeEl.attr("datetime"));
        }
        String imageUrl = meta(doc, "property", "og:image");
        if (isBlank(imageUrl)) imageUrl = meta(doc, "name", "twitter:image");
        if (isBlank(imageUrl)) imageUrl = meta(doc, "property", "og:image:url");

        String content = extractContent(doc);

        return new OutletArticle(source, url, blankToNull(title), publishedAt, blankToNull(content), blankToNull(imageUrl), Instant.now());
    }

    protected String extractContent(Document doc) {
        Elements paras = doc.select("article p");
        if (paras.isEmpty()) paras = doc.select("main p");
        if (paras.isEmpty()) paras = doc.select("div[class*=content] p");
        if (paras.isEmpty()) paras = doc.select("p");

        StringBuilder sb = new StringBuilder();
        for (Element p : paras) {
            String t = p.text();
            if (t == null || t.isBlank()) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(t.trim());
        }
        return sb.toString();
    }

    protected String meta(Document doc, String attr, String key) {
        Element e = doc.selectFirst("meta[" + attr + "=\"" + key + "\"]");
        if (e == null) return null;
        String v = e.attr("content");
        return (v == null || v.isBlank()) ? null : v.trim();
    }

    protected String textOrNull(Element e) {
        if (e == null) return null;
        String t = e.text();
        return (t == null || t.isBlank()) ? null : t.trim();
    }

    protected Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim();
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return ZonedDateTime.parse(value).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toInstant();
        } catch (Exception ignored) {
        }
        try {
            return LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant();
        } catch (Exception ignored) {
            return null;
        }
    }

    protected boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    protected String blankToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }
}
