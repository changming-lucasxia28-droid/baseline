package com.baseline.ingest;

public final class SnippetUtil {
    private SnippetUtil() {}

    public static String snippet(String content, int maxLen) {
        if (content == null) return "";
        String text = content.trim().replaceAll("\\s+", " ");
        if (text.isEmpty()) return "";
        if (maxLen <= 0) return "";
        if (text.length() <= maxLen) return text;

        int end = text.lastIndexOf('.', maxLen);
        if (end <= 0) {
            end = text.lastIndexOf(' ', maxLen);
            if (end <= 0) end = maxLen;
            return text.substring(0, end).trim();
        }
        return text.substring(0, end + 1).trim();
    }
}
