package com.baseline.gdelt;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class GdeltFilterAppTest {

    @Test
    void extractUrlFromLineUsesLastColumn() {
        String line = "a\tb\t\tccc\thttp://example.com/path";
        String url = GdeltEventsReader.extractUrlFromLine(line);
        assertEquals("http://example.com/path", url);

        String blankLast = "a\tb\t";
        assertNull(GdeltEventsReader.extractUrlFromLine(blankLast));
    }

    @Test
    void keywordMatchingIsCaseInsensitiveAndExcludeWins() {
        List<String> include = GdeltFilterApp.parseKeywords("epstein,epstein files");
        List<String> exclude = GdeltFilterApp.parseKeywords("files");

        assertTrue(GdeltFilterApp.matches("https://site.com/EPSTEIN", include, List.of()));
        assertFalse(GdeltFilterApp.matches("https://site.com/epstein-files", include, exclude));
    }

    @Test
    void sampleLimitIsEnforced() {
        List<String> samples = new ArrayList<>();
        GdeltFilterApp.addSample(samples, 2, "a");
        GdeltFilterApp.addSample(samples, 2, "b");
        GdeltFilterApp.addSample(samples, 2, "c");
        assertEquals(List.of("a", "b"), samples);
    }

    @Test
    void streamSourceUrlsSkipsBlankUrls() throws IOException {
        Path temp = Files.createTempFile("gdelt", ".tsv");
        Files.writeString(temp, "x\ty\thttp://one\n1\t2\t\n3\t4\thttp://two\n");

        List<String> urls = new ArrayList<>();
        long scanned = GdeltEventsReader.streamSourceUrls(temp, urls::add);

        assertEquals(3, scanned);
        assertEquals(List.of("http://one", "http://two"), urls);
    }
}
