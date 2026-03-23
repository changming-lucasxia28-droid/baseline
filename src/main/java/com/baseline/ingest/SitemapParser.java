package com.baseline.ingest;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXParseException;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class SitemapParser {
    private SitemapParser() {}

    public static boolean looksLikeXml(String xml) {
        if (xml == null) return false;
        String t = xml.trim();
        return t.startsWith("<") && !t.toLowerCase().startsWith("<!doctype html") && !t.toLowerCase().startsWith("<html");
    }

    public static List<String> parseUrls(String xml) throws Exception {
        if (xml == null) return List.of();
        return parseUrls(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    public static List<String> parseUrls(InputStream in) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        var builder = dbf.newDocumentBuilder();
        builder.setErrorHandler(new ErrorHandler() {
            @Override public void warning(SAXParseException exception) {}
            @Override public void error(SAXParseException exception) {}
            @Override public void fatalError(SAXParseException exception) {}
        });
        Document doc = builder.parse(in);
        doc.getDocumentElement().normalize();

        List<String> out = new ArrayList<>();

        NodeList locs = doc.getElementsByTagName("loc");
        for (int i = 0; i < locs.getLength(); i++) {
            Element loc = (Element) locs.item(i);
            String v = loc.getTextContent();
            if (v != null && !v.isBlank()) out.add(v.trim());
        }
        return out;
    }
}
