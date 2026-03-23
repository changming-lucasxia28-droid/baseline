package com.baseline.ingest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class OpenAiResponsesClient {
    private static final String ENDPOINT = "https://api.openai.com/v1/responses";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http;
    private final String apiKey;

    public OpenAiResponsesClient(String apiKey) {
        this.apiKey = apiKey;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();
    }

    public AnalysisPayload analyze(String model, String title, String content) throws Exception {
        String prompt = buildUserPrompt(title, content);
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("input", prompt + "\n\nReturn a JSON object.");
        body.put("instructions", "You summarize news articles concisely and neutrally. Return JSON only with keys: summary, topics, source_take, bias_label, bias_rationale, bias_score, reliability_score. summary: 2-4 sentences. topics: 3-5 short phrases. source_take: 1-2 sentences describing the outlet framing. bias_label: one of Left, Lean Left, Center, Lean Right, Right, Mixed, Unclear. bias_rationale: one short sentence with evidence from wording/framing. bias_score: float from -1.0 (far left) through 0.0 (center) to 1.0 (far right), use fine-grained values based on the actual article content, not just the label bucket. reliability_score: float from 0.0 (low) to 1.0 (high) based on sourcing quality (named vs unnamed sources), factual vs opinion framing, hedging language, and citation of data/evidence. Output JSON.");
        body.put("max_output_tokens", 400);
        body.put("text", Map.of("format", Map.of("type", "json_object")));

        String json = MAPPER.writeValueAsString(body);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(ENDPOINT))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IOException("OpenAI error " + res.statusCode() + ": " + res.body());
        }

        return parseResponse(res.body());
    }

    static AnalysisPayload parseResponse(String responseJson) throws Exception {
        JsonNode root = MAPPER.readTree(responseJson);
        String text = extractOutputText(root);
        if (text == null || text.isBlank()) {
            throw new IOException("OpenAI response missing output text");
        }

        JsonNode parsed = MAPPER.readTree(text);
        String summary = getText(parsed, "summary");
        String sourceTake = getText(parsed, "source_take");
        String biasLabel = getText(parsed, "bias_label");
        String biasRationale = getText(parsed, "bias_rationale");
        Double biasScore = getDouble(parsed, "bias_score");
        Double reliabilityScore = getDouble(parsed, "reliability_score");
        List<String> topics = MAPPER.convertValue(parsed.path("topics"), MAPPER.getTypeFactory().constructCollectionType(List.class, String.class));
        return new AnalysisPayload(summary, topics, sourceTake, biasLabel, biasRationale, biasScore, reliabilityScore);
    }

    private static String extractOutputText(JsonNode root) {
        JsonNode output = root.path("output");
        if (output.isArray()) {
            for (JsonNode item : output) {
                JsonNode content = item.path("content");
                if (content.isArray()) {
                    for (JsonNode c : content) {
                        String type = c.path("type").asText();
                        if ("output_text".equals(type)) {
                            String t = c.path("text").asText();
                            if (t != null && !t.isBlank()) return t;
                        }
                    }
                }
            }
        }
        String fallback = root.path("output_text").asText();
        return (fallback == null || fallback.isBlank()) ? null : fallback;
    }

    private static String getText(JsonNode node, String key) {
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) return null;
        String t = v.asText();
        return (t == null || t.isBlank()) ? null : t.trim();
    }

    private static Double getDouble(JsonNode node, String key) {
        JsonNode v = node.get(key);
        if (v == null || v.isNull()) return null;
        if (v.isNumber()) return v.asDouble();
        try { return Double.parseDouble(v.asText()); } catch (NumberFormatException e) { return null; }
    }

    private static String buildUserPrompt(String title, String content) {
        String t = (title == null) ? "" : title;
        String c = (content == null) ? "" : content;
        return "TITLE:\n" + t + "\n\nCONTENT:\n" + c;
    }

    public record AnalysisPayload(String summary, List<String> topics, String sourceTake, String biasLabel, String biasRationale, Double biasScore, Double reliabilityScore) {}
}
