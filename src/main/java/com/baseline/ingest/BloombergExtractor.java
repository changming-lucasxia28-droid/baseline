package com.baseline.ingest;

import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;

public final class BloombergExtractor extends BaseExtractor {
    public BloombergExtractor() {
        super("bloomberg");
    }

    @Override
    protected String extractContent(Document doc) {
        Elements paras = doc.select("article p");
        if (paras.isEmpty()) paras = doc.select("div[class*=body] p");
        if (paras.isEmpty()) paras = doc.select("div[class*=article] p");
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
