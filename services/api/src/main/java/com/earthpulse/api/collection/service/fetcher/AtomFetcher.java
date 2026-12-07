package com.earthpulse.api.collection.service.fetcher;

import com.earthpulse.api.collection.dto.RawFeedItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Parser for Atom 1.0 syndication feeds with strict XML External Entity (XXE) protection.
 */
@Component
public class AtomFetcher {

    private static final Logger log = LoggerFactory.getLogger(AtomFetcher.class);

    /**
     * Parses Atom XML string into raw feed items.
     */
    public List<RawFeedItem> parseAtom(String xmlContent) {
        if (xmlContent == null || xmlContent.isBlank()) {
            return Collections.emptyList();
        }

        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
            dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);

            DocumentBuilder db = dbf.newDocumentBuilder();
            Document doc = db.parse(new ByteArrayInputStream(xmlContent.getBytes(StandardCharsets.UTF_8)));

            NodeList entries = doc.getElementsByTagName("entry");
            List<RawFeedItem> result = new ArrayList<>(entries.getLength());

            for (int i = 0; i < entries.getLength(); i++) {
                Node node = entries.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element elem = (Element) node;

                String title = getChildText(elem, "title");
                String id = getChildText(elem, "id");
                String summary = getChildText(elem, "summary");
                if (summary == null) summary = getChildText(elem, "content");
                String author = extractAuthor(elem);
                Instant publishedAt = parseDate(getChildText(elem, "published"));
                if (publishedAt == null) publishedAt = parseDate(getChildText(elem, "updated"));

                String link = extractLink(elem);
                String category = extractCategory(elem);

                String effectiveUrl = link != null && !link.isBlank() ? link : id;
                if (effectiveUrl != null && !effectiveUrl.isBlank() && title != null && !title.isBlank()) {
                    result.add(new RawFeedItem(
                            effectiveUrl.trim(),
                            title.trim(),
                            summary != null ? summary.trim() : null,
                            author,
                            publishedAt,
                            id,
                            null,
                            category,
                            Collections.emptyMap()
                    ));
                }
            }

            return result;
        } catch (Exception e) {
            log.warn("Failed to parse Atom XML feed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private String extractLink(Element entry) {
        NodeList links = entry.getElementsByTagName("link");
        String alternate = null;
        String general = null;

        for (int i = 0; i < links.getLength(); i++) {
            if (links.item(i).getNodeType() == Node.ELEMENT_NODE) {
                Element linkElem = (Element) links.item(i);
                String href = linkElem.getAttribute("href");
                String rel = linkElem.getAttribute("rel");
                if ("alternate".equalsIgnoreCase(rel) || rel.isBlank()) {
                    alternate = href;
                    break;
                }
                if (general == null && !href.isBlank()) {
                    general = href;
                }
            }
        }
        return alternate != null ? alternate : general;
    }

    private String extractAuthor(Element entry) {
        NodeList authors = entry.getElementsByTagName("author");
        if (authors.getLength() > 0 && authors.item(0).getNodeType() == Node.ELEMENT_NODE) {
            Element authorElem = (Element) authors.item(0);
            return getChildText(authorElem, "name");
        }
        return null;
    }

    private String extractCategory(Element entry) {
        NodeList categories = entry.getElementsByTagName("category");
        if (categories.getLength() > 0 && categories.item(0).getNodeType() == Node.ELEMENT_NODE) {
            Element catElem = (Element) categories.item(0);
            String term = catElem.getAttribute("term");
            return term != null && !term.isBlank() ? term : catElem.getAttribute("label");
        }
        return null;
    }

    private String getChildText(Element parent, String tagName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() > 0 && list.item(0).getTextContent() != null) {
            return list.item(0).getTextContent().trim();
        }
        return null;
    }

    private Instant parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        try {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(trimmed, Instant::from);
        } catch (Exception ignored) {}
        try {
            return Instant.parse(trimmed);
        } catch (Exception ignored) {}
        try {
            return DateTimeFormatter.RFC_1123_DATE_TIME.parse(trimmed, Instant::from);
        } catch (Exception ignored) {}
        return null;
    }
}
