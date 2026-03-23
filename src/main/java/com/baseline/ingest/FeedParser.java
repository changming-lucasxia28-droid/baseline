package com.baseline.ingest;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXParseException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class FeedParser {
    private FeedParser() {}

    public static List<FeedItem> parse(InputStream in) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        // Be permissive and quiet on malformed feeds
        var builder = dbf.newDocumentBuilder();
        builder.setErrorHandler(new ErrorHandler() {
            @Override public void warning(SAXParseException exception) {}
            @Override public void error(SAXParseException exception) {}
            @Override public void fatalError(SAXParseException exception) {}
        });
        Document doc = builder.parse(in);
        doc.getDocumentElement().normalize();

        List<FeedItem> items = new ArrayList<>();

        NodeList rssItems = doc.getElementsByTagName("item");
        for (int i = 0; i < rssItems.getLength(); i++) {
            Element item = (Element) rssItems.item(i);
            String link = text(item, "link");
            String title = text(item, "title");
            String description = text(item, "description");
            Instant pub = parseDate(text(item, "pubDate"));
            String imageUrl = firstNonBlank(
                    attr(item, "enclosure", "url"),
                    attr(item, "media:thumbnail", "url"),
                    attr(item, "media:content", "url")
            );
            if (link != null && !link.isBlank()) {
                items.add(new FeedItem(link.trim(), safe(title), pub, safe(description), safe(imageUrl)));
            }
        }

        NodeList atomEntries = doc.getElementsByTagName("entry");
        for (int i = 0; i < atomEntries.getLength(); i++) {
            Element entry = (Element) atomEntries.item(i);
            String title = text(entry, "title");
            String description = firstNonBlank(text(entry, "summary"), text(entry, "content"));
            String updated = text(entry, "updated");
            String published = text(entry, "published");
            Instant pub = parseDate(updated != null ? updated : published);

            String link = null;
            NodeList links = entry.getElementsByTagName("link");
            for (int j = 0; j < links.getLength(); j++) {
                Element l = (Element) links.item(j);
                if (l.hasAttribute("href")) {
                    link = l.getAttribute("href");
                    break;
                }
            }
            if (link != null && !link.isBlank()) {
                items.add(new FeedItem(link.trim(), safe(title), pub, safe(description), null));
            }
        }

        return items;
    }

    public static List<FeedItem> parse(String xml) throws Exception {
        if (xml == null) return List.of();
        String trimmed = xml.trim();
        if (trimmed.startsWith("<!doctype html") || trimmed.startsWith("<html")) {
            return List.of();
        }
        return parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String text(Element el, String tag) {
        NodeList nodes = el.getElementsByTagName(tag);
        if (nodes.getLength() == 0) return null;
        String v = nodes.item(0).getTextContent();
        return v == null ? null : v.trim();
    }

    private static String attr(Element el, String tag, String attribute) {
        NodeList nodes = el.getElementsByTagName(tag);
        if (nodes.getLength() == 0) return null;
        Element node = (Element) nodes.item(0);
        if (!node.hasAttribute(attribute)) return null;
        String v = node.getAttribute(attribute);
        return v == null ? null : v.trim();
    }

    private static Instant parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String r = raw.trim();
        try {
            return ZonedDateTime.parse(r, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (Exception ignored) {}
        try {
            return OffsetDateTime.parse(r).toInstant();
        } catch (Exception ignored) {}
        try {
            return Instant.parse(r);
        } catch (Exception ignored) {}
        return null;
    }

    private static String safe(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
