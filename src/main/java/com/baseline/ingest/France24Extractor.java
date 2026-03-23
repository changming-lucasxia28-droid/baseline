package com.baseline.ingest;

import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;

public final class France24Extractor extends BaseExtractor {
    public France24Extractor() {
        super("france24");
    }

    @Override
    protected String extractContent(Document doc) {
        Elements paras = doc.select("article p");
        if (paras.isEmpty()) paras = doc.select("div.t-content__body p");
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
