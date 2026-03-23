package com.baseline.ingest;

import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;

public final class GuardianExtractor extends BaseExtractor {
    public GuardianExtractor() {
        super("guardian");
    }

    @Override
    protected String extractContent(Document doc) {
        Elements paras = doc.select("article p");
        if (paras.isEmpty()) paras = doc.select("div[data-gu-name=body] p");
        if (!paras.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            paras.forEach(p -> {
                String t = p.text();
                if (t == null || t.isBlank()) return;
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(t.trim());
            });
            return sb.toString();
        }
        return super.extractContent(doc);
    }
}
