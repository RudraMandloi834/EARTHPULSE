package com.earthpulse.api.collection.service;

import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import org.springframework.stereotype.Component;

import java.net.http.HttpRequest;

/**
 * Manages incremental fetch checkpoints (HTTP ETags, Last-Modified dates, cursors).
 */
@Component
public class CollectionCheckpointService {

    /**
     * Applies conditional GET headers (If-None-Match, If-Modified-Since) if cached checkpoints exist.
     */
    public void applyConditionalHeaders(HttpRequest.Builder requestBuilder, PublisherSourceEntity source) {
        if (source.getCurrentEtag() != null && !source.getCurrentEtag().isBlank()) {
            requestBuilder.header("If-None-Match", source.getCurrentEtag().trim());
        }
        if (source.getCurrentLastModified() != null && !source.getCurrentLastModified().isBlank()) {
            requestBuilder.header("If-Modified-Since", source.getCurrentLastModified().trim());
        }
    }
}
