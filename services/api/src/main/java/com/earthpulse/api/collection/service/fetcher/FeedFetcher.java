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
 * Parser for RSS 2.0 and RDF syndication feeds with strict XML External Entity (XXE) protection.
 */
@Component
public class FeedFetcher {

    private static final Logger log = LoggerFactory.getLogger(FeedFetcher.class);

    /**
     * Parses RSS XML string into raw feed items.
     */
    public List<RawFeedItem> parseRss(String xmlContent) {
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

            NodeList items = doc.getElementsByTagName("item");
            List<RawFeedItem> result = new ArrayList<>(items.getLength());

            for (int i = 0; i < items.getLength(); i++) {
                Node node = items.item(i);
                if (node.getNodeType() != Node.ELEMENT_NODE) continue;
                Element elem = (Element) node;

                String title = getChildText(elem, "title");
                String link = getChildText(elem, "link");
                String guid = getChildText(elem, "guid");
                String description = getChildText(elem, "description");
                String author = getChildText(elem, "author");
                if (author == null) author = getChildText(elem, "dc:creator");
                String category = getChildText(elem, "category");
                Instant pubDate = parseDate(getChildText(elem, "pubDate"));
                if (pubDate == null) pubDate = parseDate(getChildText(elem, "dc:date"));

                String enclosureUrl = getAttribute(elem, "enclosure", "url");
                if (enclosureUrl == null) enclosureUrl = getAttribute(elem, "media:content", "url");
                if (enclosureUrl == null) enclosureUrl = getAttribute(elem, "media:thumbnail", "url");

                String effectiveUrl = link != null && !link.isBlank() ? link : guid;
                if (effectiveUrl != null && !effectiveUrl.isBlank() && title != null && !title.isBlank()) {
                    result.add(new RawFeedItem(
                            effectiveUrl.trim(),
                            title.trim(),
                            description != null ? description.trim() : null,
                            author != null ? author.trim() : null,
                            pubDate,
                            guid,
                            enclosureUrl,
                            category,
                            Collections.emptyMap()
                    ));
                }
            }

            return result;
        } catch (Exception e) {
            log.warn("Failed to parse RSS XML feed: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private String getChildText(Element parent, String tagName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() > 0 && list.item(0).getTextContent() != null) {
            return list.item(0).getTextContent().trim();
        }
        return null;
    }

    private String getAttribute(Element parent, String tagName, String attrName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() > 0 && list.item(0).getNodeType() == Node.ELEMENT_NODE) {
            Element elem = (Element) list.item(0);
            String val = elem.getAttribute(attrName);
            return val != null && !val.isBlank() ? val.trim() : null;
        }
        return null;
    }

    private Instant parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        try {
            return DateTimeFormatter.RFC_1123_DATE_TIME.parse(trimmed, Instant::from);
        } catch (Exception ignored) {}
        try {
            return Instant.parse(trimmed);
        } catch (Exception ignored) {}
        try {
            return DateTimeFormatter.ISO_OFFSET_DATE_TIME.parse(trimmed, Instant::from);
        } catch (Exception ignored) {}
        return null;
    }
}
