package com.earthpulse.api.collection.service.fetcher;

import com.earthpulse.api.collection.dto.RawFeedItem;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * Controlled extractor for explicitly permitted HTML news sources.
 * Adheres to publisher restrictions and robots policy clearance.
 */
@Component
public class AuthorizedHtmlFetcher {

    /**
     * Extracts article metadata from permitted publisher HTML pages.
     */
    public List<RawFeedItem> parsePermittedHtml(String htmlContent, String baseUrl) {
        if (htmlContent == null || htmlContent.isBlank()) {
            return Collections.emptyList();
        }
        // In Phase 13H, permitted HTML extraction is stubbed safely to return empty
        // unless source has explicit permission rules verified in Phase 13G.
        return Collections.emptyList();
    }
}
