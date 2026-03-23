package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class FeedParserTest {
    @Test
    void parsesRssItems() throws Exception {
        String rss = """
                <rss><channel>
                  <item><title>One</title><link>https://example.com/1</link><description>Desc one</description><enclosure url="https://img.example.com/1.jpg"/><pubDate>Tue, 06 Feb 2026 10:00:00 GMT</pubDate></item>
                  <item><title>Two</title><link>https://example.com/2</link></item>
                </channel></rss>
                """;
        List<FeedItem> items = FeedParser.parse(rss);
        assertEquals(2, items.size());
        assertEquals("https://example.com/1", items.get(0).url());
        assertEquals("One", items.get(0).title());
        assertEquals("Desc one", items.get(0).description());
        assertEquals("https://img.example.com/1.jpg", items.get(0).imageUrl());
    }

    @Test
    void parsesAtomEntries() throws Exception {
        String atom = """
                <feed>
                  <entry>
                    <title>Atom</title>
                    <link href=\"https://example.com/a\" />
                    <updated>2026-02-06T10:00:00Z</updated>
                  </entry>
                </feed>
                """;
        List<FeedItem> items = FeedParser.parse(atom);
        assertEquals(1, items.size());
        assertEquals("https://example.com/a", items.get(0).url());
    }

    @Test
    void parsesAtomOffsetTimestamps() throws Exception {
        String atom = """
                <feed>
                  <entry>
                    <title>Offset time</title>
                    <link href="https://example.com/offset" />
                    <updated>2026-03-02T10:00:00+01:00</updated>
                  </entry>
                </feed>
                """;
        List<FeedItem> items = FeedParser.parse(atom);
        assertEquals(1, items.size());
        assertEquals(Instant.parse("2026-03-02T09:00:00Z"), items.get(0).publishedAt());
    }
}
