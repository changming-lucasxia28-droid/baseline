package com.baseline.ingest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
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

public class OutletAnalyzeApp {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    public static void main(String[] args) throws Exception {
        if (args.length == 0) usageAndExit("Missing required output directory.");

        String outputRoot = null;
        LocalDate date = defaultDate();
        Set<String> include = new LinkedHashSet<>(List.of("bbc", "ap", "npr", "bloomberg", "guardian", "france24", "propublica", "cfr", "ft"));
        String model = "gpt-4.1-mini";
        boolean overwrite = false;

        for (String arg : args) {
            if (arg.startsWith("--date=")) {
                date = LocalDate.parse(arg.substring("--date=".length()));
            } else if (arg.startsWith("--include=")) {
                include = parseInclude(arg.substring("--include=".length()));
            } else if (arg.startsWith("--model=")) {
                model = arg.substring("--model=".length()).trim();
            } else if (arg.equals("--overwrite")) {
                overwrite = true;
            } else if (arg.startsWith("--")) {
                usageAndExit("Unknown option: " + arg);
            } else if (outputRoot == null) {
                outputRoot = arg;
            } else {
                usageAndExit("Unexpected extra positional arg: " + arg);
            }
        }

        if (outputRoot == null || outputRoot.isBlank()) usageAndExit("Missing required output directory.");

        String apiKey = EnvVars.get("OPENAI_API_KEY", "OPENAI_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            usageAndExit("Missing OPENAI API key (set OPENAI_API_KEY).");
        }

        AnalyzeResult result = run(Path.of(outputRoot), date, include, model, overwrite, apiKey, 3);
        for (String source : include) {
            Integer count = result.analyzedPerSource().getOrDefault(source, 0);
            Path out = Path.of(outputRoot)
                    .resolve("analysis")
                    .resolve(date.toString())
                    .resolve(source + ".jsonl");
            System.out.println("Wrote " + count + " analyzed articles for " + source + " -> " + out);
            String err = result.errorsPerSource().get(source);
            if (err != null && !err.isBlank()) {
                System.out.println("[" + source + "] " + err);
            }
        }
    }

    public static AnalyzeResult run(
            Path outputRoot,
            LocalDate date,
            Set<String> include,
            String model,
            boolean overwrite,
            String apiKey,
            int maxRetries
    ) throws Exception {
        return run(outputRoot, date, include, model, overwrite, apiKey, maxRetries, null);
    }

    public static AnalyzeResult run(
            Path outputRoot,
            LocalDate date,
            Set<String> include,
            String model,
            boolean overwrite,
            String apiKey,
            int maxRetries,
            ProgressListener progressListener
    ) throws Exception {
        OpenAiResponsesClient client = new OpenAiResponsesClient(apiKey);
        Map<String, Integer> counts = new LinkedHashMap<>();
        Map<String, String> errors = new LinkedHashMap<>();

        for (String source : include) {
            Path input = outputRoot.resolve("outlets").resolve(date.toString()).resolve(source + ".jsonl");
            if (!Files.exists(input)) {
                System.out.println("Missing input (skipped): " + input);
                counts.put(source, 0);
                continue;
            }

            Path out = outputRoot
                    .resolve("analysis")
                    .resolve(date.toString())
                    .resolve(source + ".jsonl");
            Files.createDirectories(out.getParent());

            Set<String> existing = overwrite ? Set.of() : readExistingUrls(out);

            List<OutletArticle> articles = readJsonl(input);
            articles = dedupeByUrl(articles);
            articles = articles.stream()
                    .filter(a -> ArticleFilter.isArticlePage(a, 300, 2))
                    .filter(a -> a.url() != null && !existing.contains(a.url()))
                    .toList();
            if (progressListener != null) {
                progressListener.onSourcePlanned(source, articles.size());
            }

            System.out.println("Analyzing " + articles.size() + " articles for " + source + " (model=" + model + ")");
            int processed = 0;

            var openOpts = overwrite
                    ? new java.nio.file.OpenOption[]{java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING}
                    : new java.nio.file.OpenOption[]{Files.exists(out) ? java.nio.file.StandardOpenOption.APPEND : java.nio.file.StandardOpenOption.CREATE};

            try (BufferedWriter bw = Files.newBufferedWriter(out, StandardCharsets.UTF_8, openOpts)) {
                int idx = 0;
                for (OutletArticle a : articles) {
                    idx++;
                    try {
                        OpenAiResponsesClient.AnalysisPayload payload = callWithRetries(client, model, a.title(), a.content(), maxRetries);
                        ArticleAnalysis analysis = new ArticleAnalysis(
                                source,
                                a.url(),
                                a.title(),
                                a.publishedAt(),
                                a.imageUrl(),
                                payload.summary(),
                                payload.topics(),
                                payload.sourceTake(),
                                payload.biasLabel(),
                                payload.biasRationale(),
                                payload.biasScore(),
                                payload.reliabilityScore(),
                                Instant.now()
                        );
                        bw.write(MAPPER.writeValueAsString(analysis));
                        bw.newLine();
                        processed++;
                        if (idx % 10 == 0) {
                            System.out.println("  processed " + idx + "/" + articles.size());
                        }
                    } catch (Exception e) {
                        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                        errors.put(source, msg);
                    } finally {
                        if (progressListener != null) {
                            progressListener.onSourceProgress(source, idx, articles.size());
                        }
                    }
                }
            }
            counts.put(source, processed);
            System.out.println("Wrote analysis -> " + out);
        }
        return new AnalyzeResult(date, counts, errors);
    }

    private static OpenAiResponsesClient.AnalysisPayload callWithRetries(OpenAiResponsesClient client, String model, String title, String content, int maxTries) throws Exception {
        int attempt = 0;
        long backoff = 1000L;
        while (true) {
            attempt++;
            try {
                return client.analyze(model, title, content);
            } catch (Exception e) {
                if (attempt >= maxTries) throw e;
                Thread.sleep(backoff);
                backoff *= 2;
            }
        }
    }

    private static Set<String> parseInclude(String raw) {
        Set<String> out = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String p = part.trim().toLowerCase(Locale.ROOT);
            if (!p.isBlank()) out.add(p);
        }
        return out.isEmpty() ? new LinkedHashSet<>(List.of("bbc", "ap", "npr", "bloomberg", "guardian", "france24", "propublica", "cfr", "ft")) : out;
    }

    private static List<OutletArticle> readJsonl(Path path) throws Exception {
        List<OutletArticle> out = new ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                out.add(MAPPER.readValue(line, OutletArticle.class));
            }
        }
        return out;
    }

    private static List<OutletArticle> dedupeByUrl(List<OutletArticle> articles) {
        Map<String, OutletArticle> seen = new LinkedHashMap<>();
        for (OutletArticle a : articles) {
            if (a == null || a.url() == null || a.url().isBlank()) continue;
            seen.putIfAbsent(a.url(), a);
        }
        return new ArrayList<>(seen.values());
    }

    private static Set<String> readExistingUrls(Path out) throws Exception {
        Set<String> urls = new LinkedHashSet<>();
        if (!Files.exists(out)) return urls;
        try (BufferedReader br = Files.newBufferedReader(out, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                try {
                    ArticleAnalysis a = MAPPER.readValue(line, ArticleAnalysis.class);
                    if (a.url() != null) urls.add(a.url());
                } catch (Exception ignored) {
                    // skip malformed lines
                }
            }
        }
        return urls;
    }

    private static void usageAndExit(String msg) {
        System.out.println("ERROR: " + msg);
        System.out.println("Usage: java ... com.baseline.ingest.OutletAnalyzeApp <outputRoot> [--date=YYYY-MM-DD] [--include=bbc,ap,npr,bloomberg,guardian,france24,propublica,cfr,ft] [--model=gpt-4.1-mini] [--overwrite]");
        System.exit(1);
    }

    static LocalDate defaultDate() {
        return LocalDate.now(ZoneId.systemDefault());
    }

    public record AnalyzeResult(
            LocalDate date,
            Map<String, Integer> analyzedPerSource,
            Map<String, String> errorsPerSource
    ) {}

    public interface ProgressListener {
        void onSourcePlanned(String source, int total);
        void onSourceProgress(String source, int completed, int total);
    }
}
