package com.baseline.gdelt;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

public final class GdeltEventsReader {
    private GdeltEventsReader() {}

    public record GdeltGeo(String place, String countryCode, double lat, double lon) {}
    public record GdeltEventRow(String url, GdeltGeo geo) {}

    public static long streamSourceUrls(Path file, Consumer<String> onUrl) throws IOException {
        long scanned = 0;
        try (BufferedReader br = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                scanned++;
                String url = extractUrlFromLine(line);
                if (url != null) onUrl.accept(url);
            }
        }
        return scanned;
    }

    public static String extractUrlFromLine(String line) {
        if (line == null || line.isBlank()) return null;
        String[] fields = line.split("\t", -1);
        if (fields.length == 0) return null;
        String url = fields[fields.length - 1];
        if (url == null) return null;
        url = url.trim();
        return url.isEmpty() ? null : url;
    }

    public static GdeltEventRow parseRow(String line) {
        if (line == null || line.isBlank()) return new GdeltEventRow(null, null);
        String[] f = line.split("\t", -1);
        if (f.length == 0) return new GdeltEventRow(null, null);
        String url = safeTrim(f[f.length - 1]);
        if (url != null && url.isBlank()) url = null;
        GdeltGeo geo = extractGeo(f);
        return new GdeltEventRow(url, geo);
    }

    private static GdeltGeo extractGeo(String[] f) {
        if (f == null || f.length < 24) return null;
        // Primary schema in downloaded GDELT .export.CSV files is 58 columns.
        // Absolute positions (0-based):
        // Actor1Geo: FullName 36, Country 37, Lat 39, Lon 40
        // Actor2Geo: FullName 43, Country 44, Lat 46, Lon 47
        // ActionGeo: FullName 50, Country 51, Lat 53, Lon 54
        if (f.length >= 55) {
            GdeltGeo action = geoAt(f, 50, 51, 53, 54);
            if (action != null) return action;
            GdeltGeo actor2 = geoAt(f, 43, 44, 46, 47);
            if (actor2 != null) return actor2;
            GdeltGeo actor1 = geoAt(f, 36, 37, 39, 40);
            if (actor1 != null) return actor1;
        }

        // Fallback for unexpected variants using end-relative offsets.
        int n = f.length;
        GdeltGeo action = geoAt(f, n - 7, n - 6, n - 4, n - 3);
        if (action != null) return action;
        GdeltGeo actor2 = geoAt(f, n - 14, n - 13, n - 11, n - 10);
        if (actor2 != null) return actor2;
        return geoAt(f, n - 21, n - 20, n - 18, n - 17);
    }

    private static GdeltGeo geoAt(String[] f, int placeIdx, int ccIdx, int latIdx, int lonIdx) {
        if (f == null) return null;
        if (placeIdx < 0 || ccIdx < 0 || latIdx < 0 || lonIdx < 0) return null;
        if (placeIdx >= f.length || ccIdx >= f.length || latIdx >= f.length || lonIdx >= f.length) return null;
        Double lat = parseDouble(f[latIdx]);
        Double lon = parseDouble(f[lonIdx]);
        if (lat == null || lon == null) return null;
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return null;
        String place = safeTrim(f[placeIdx]);
        String cc = safeTrim(f[ccIdx]);
        if (place == null || place.isBlank()) place = cc;
        return new GdeltGeo(place, cc, lat, lon);
    }

    private static Double parseDouble(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Double.parseDouble(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeTrim(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
