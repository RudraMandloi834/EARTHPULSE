package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.config.CricketProviderProperties;
import com.earthpulse.api.cricket.model.CricketProvider;
import org.springframework.stereotype.Service;

/**
 * Resolves the concrete adapter for a provider. Adapters are always Spring
 * beans; API keys are validated lazily on first outbound request so the rest
 * of the application can boot without cricket credentials.
 */
@Service
public class CricketProviderRegistry {

    private final BigBallsCricketClient bigBallsClient;
    private final HighlightlyCricketClient highlightlyClient;
    private final CricketProviderProperties properties;

    public CricketProviderRegistry(BigBallsCricketClient bigBallsClient,
                                   HighlightlyCricketClient highlightlyClient,
                                   CricketProviderProperties properties) {
        this.bigBallsClient = bigBallsClient;
        this.highlightlyClient = highlightlyClient;
        this.properties = properties;
    }

    public BigBallsCricketClient bigBalls() {
        return bigBallsClient;
    }

    public HighlightlyCricketClient highlightly() {
        return highlightlyClient;
    }

    public boolean isConfigured(CricketProvider provider) {
        return switch (provider) {
            case BIGBALLS -> properties.isBigBallsApiKeyConfigured();
            case HIGHLIGHTLY -> properties.isHighlightlyApiKeyConfigured();
        };
    }

    public boolean hasAnyProvider() {
        return isConfigured(CricketProvider.BIGBALLS) || isConfigured(CricketProvider.HIGHLIGHTLY);
    }
}
