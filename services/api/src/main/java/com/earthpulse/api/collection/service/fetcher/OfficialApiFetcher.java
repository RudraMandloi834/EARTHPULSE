package com.earthpulse.api.collection.service.fetcher;

import com.earthpulse.api.collection.dto.RawFeedItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Adapter for fetching and parsing structured news articles from documented official publisher APIs.
 */
@Component
public class OfficialApiFetcher {

    private static final Logger log = LoggerFactory.getLogger(OfficialApiFetcher.class);
    private final ObjectMapper objectMapper;

    public OfficialApiFetcher(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Parses standard official API JSON responses containing article arrays.
     */
    public List<RawFeedItem> parseApiResponse(String jsonContent) {
        if (jsonContent == null || jsonContent.isBlank()) {
            return Collections.emptyList();
        }

        try {
            JsonNode root = objectMapper.readTree(jsonContent);
            JsonNode dataNode = root.has("data") ? root.get("data")
                    : root.has("articles") ? root.get("articles")
                    : root.has("items") ? root.get("items")
                    : root.isArray() ? root : null;

            if (dataNode == null || !dataNode.isArray()) {
                return Collections.emptyList();
            }

            List<RawFeedItem> items = new ArrayList<>(dataNode.size());
            for (JsonNode node : dataNode) {
                String url = getText(node, "url", "link", "canonicalUrl");
                String title = getText(node, "title", "headline");
                String description = getText(node, "description", "summary", "snippet");
                String author = getText(node, "author", "creator");
                String pubDateStr = getText(node, "published_at", "publishedAt", "pubDate", "date");
                Instant publishedAt = null;
                if (pubDateStr != null && !pubDateStr.isBlank()) {
                    try {
                        publishedAt = Instant.parse(pubDateStr.trim());
                    } catch (Exception ignored) {}
                }

                if (url != null && !url.isBlank() && title != null && !title.isBlank()) {
                    items.add(new RawFeedItem(url.trim(), title.trim(), description, author, publishedAt, null, null, null, Collections.emptyMap()));
                }
            }

            return items;
        } catch (Exception e) {
            log.warn("Failed to parse official API JSON: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private String getText(JsonNode node, String... fieldNames) {
        for (String field : fieldNames) {
            if (node.has(field) && !node.get(field).isNull()) {
                String text = node.get(field).asText();
                if (text != null && !text.isBlank()) return text;
            }
        }
        return null;
    }
}
