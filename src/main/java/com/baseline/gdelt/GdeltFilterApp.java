package com.baseline.gdelt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GdeltFilterApp {
    private GdeltFilterApp() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 0) usageAndExit("Missing required file path.");

        String path = null;
        List<String> include = parseKeywords("epstein,epstein files");
        List<String> exclude = List.of();
        int sampleLimit = 20;

        for (String arg : args) {
            if (arg.startsWith("--include=")) {
                include = parseKeywords(arg.substring("--include=".length()));
            } else if (arg.startsWith("--exclude=")) {
                exclude = parseKeywords(arg.substring("--exclude=".length()));
            } else if (arg.startsWith("--sample=")) {
                sampleLimit = parseInt(arg.substring("--sample=".length()), 20);
            } else if (arg.startsWith("--")) {
                usageAndExit("Unknown option: " + arg);
            } else if (path == null) {
                path = arg;
            } else {
                usageAndExit("Unexpected extra positional arg: " + arg);
            }
        }

        if (path == null) usageAndExit("Missing required file path.");
        Path file = Path.of(path);
        if (!Files.exists(file) || !Files.isReadable(file)) {
            usageAndExit("Input file missing or unreadable: " + file);
        }

        final List<String> includeKeywords = List.copyOf(include);
        final List<String> excludeKeywords = List.copyOf(exclude);
        final int sampleLimitFinal = sampleLimit;

        long[] matched = {0L};
        List<String> samples = new ArrayList<>();
        long scanned = GdeltEventsReader.streamSourceUrls(file, url -> {
            if (matches(url, includeKeywords, excludeKeywords)) {
                matched[0]++;
                addSample(samples, sampleLimitFinal, url);
            }
        });

        System.out.println("GDELT filter results");
        System.out.println("Input: " + file);
        System.out.println("Include: " + String.join(",", includeKeywords));
        System.out.println("Exclude: " + String.join(",", excludeKeywords));
        System.out.println("Rows scanned: " + scanned);
        System.out.println("Rows matched: " + matched[0]);
        System.out.println("Sample limit: " + sampleLimitFinal);
        System.out.println();
        System.out.println("Sample matched URLs:");
        for (String s : samples) {
            System.out.println("- " + s);
        }
    }

    public static List<String> parseKeywords(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            String p = part.trim().toLowerCase(Locale.ROOT);
            if (!p.isBlank()) out.add(p);
        }
        return out;
    }

    public static boolean matches(String url, List<String> include, List<String> exclude) {
        if (url == null || url.isBlank()) return false;
        String s = url.toLowerCase(Locale.ROOT);
        boolean hasInclude = include == null || include.isEmpty();
        if (!hasInclude) {
            for (String kw : include) {
                if (kw != null && !kw.isBlank() && s.contains(kw.toLowerCase(Locale.ROOT))) {
                    hasInclude = true;
                    break;
                }
            }
        }
        if (!hasInclude) return false;
        if (exclude != null) {
            for (String kw : exclude) {
                if (kw != null && !kw.isBlank() && s.contains(kw.toLowerCase(Locale.ROOT))) {
                    return false;
                }
            }
        }
        return true;
    }

    public static void addSample(List<String> samples, int limit, String url) {
        if (samples == null || url == null) return;
        if (samples.size() < Math.max(0, limit)) samples.add(url);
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
        System.out.println("Usage: java ... com.baseline.gdelt.GdeltFilterApp <path> [--include=kw1,kw2] [--exclude=kw1,kw2] [--sample=N]");
        System.exit(1);
    }
}
