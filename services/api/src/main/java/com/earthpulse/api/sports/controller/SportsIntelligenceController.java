package com.earthpulse.api.sports.controller;

import com.earthpulse.api.sports.dto.SportsSpotlightFeedResponse;
import com.earthpulse.api.sports.service.SportsSpotlightFeedService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public read API for the unified Sports Spotlight feed.
 *
 * <p>Read-only and DB-backed: the news half comes from the existing first-party
 * crawler database and the match half from the existing cricket provider
 * architecture. The response is cached server-side, so carousel rotation never
 * triggers a crawler run or a provider call.</p>
 */
@RestController
@RequestMapping("/api/v1/sports")
public class SportsIntelligenceController {

    private final SportsSpotlightFeedService feedService;

    public SportsIntelligenceController(SportsSpotlightFeedService feedService) {
        this.feedService = feedService;
    }

    /**
     * GET /api/v1/sports/spotlight — ranked sports intelligence feed.
     *
     * @param limit maximum number of cards (1–20, default 12)
     */
    @GetMapping("/spotlight")
    public ResponseEntity<SportsSpotlightFeedResponse> getSpotlight(
            @RequestParam(value = "limit", required = false) Integer limit) {
        return ResponseEntity.ok(feedService.getSpotlightFeed(limit));
    }
}
