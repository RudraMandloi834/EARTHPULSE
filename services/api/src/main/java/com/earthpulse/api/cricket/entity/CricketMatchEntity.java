package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.OffsetDateTime;

@Entity
@Table(name = "cricket_matches")
public class CricketMatchEntity {

    @Id
    @Column(name = "id", nullable = false, length = 64)
    private String id;

    @Column(name = "provider", nullable = false, length = 20)
    private String provider;

    @Column(name = "provider_id", length = 255)
    private String providerId;

    @Column(name = "status", length = 20)
    private String status;

    @Column(name = "raw_status", length = 64)
    private String rawStatus;

    @Column(name = "match_phase", length = 20)
    private String matchPhase;

    @Column(name = "status_provider", length = 20)
    private String statusProvider;

    @Column(name = "status_observed_at")
    private Instant statusObservedAt;

    @Column(name = "format", length = 32)
    private String format;

    @Column(name = "raw_format", length = 64)
    private String rawFormat;

    @Column(name = "series", length = 255)
    private String series;

    @Column(name = "venue", length = 255)
    private String venue;

    @Column(name = "headline", length = 500)
    private String headline;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "teams", columnDefinition = "jsonb")
    private String teams;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "score", columnDefinition = "jsonb")
    private String score;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "innings", columnDefinition = "jsonb")
    private String innings;

    @Column(name = "scorecard_available")
    private Boolean scorecardAvailable;

    @Column(name = "primary_provider", length = 20)
    private String primaryProvider;

    @Column(name = "scheduled_at")
    private OffsetDateTime scheduledAt;

    @Column(name = "actual_start_at")
    private OffsetDateTime actualStartAt;

    @Column(name = "venue_timezone", length = 64)
    private String venueTimezone;

    @Column(name = "home_team_id", length = 64)
    private String homeTeamId;

    @Column(name = "away_team_id", length = 64)
    private String awayTeamId;

    @Column(name = "series_id", length = 64)
    private String seriesId;

    @Column(name = "category", length = 24)
    private String category;

    @Column(name = "scope", length = 24)
    private String scope;

    @Column(name = "is_india_match", nullable = false)
    private boolean indiaMatch;

    @Column(name = "india_category", length = 32)
    private String indiaCategory;

    @Column(name = "round", length = 128)
    private String round;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "linescore", columnDefinition = "jsonb")
    private String linescore;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderId() { return providerId; }
    public void setProviderId(String providerId) { this.providerId = providerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRawStatus() { return rawStatus; }
    public void setRawStatus(String rawStatus) { this.rawStatus = rawStatus; }
    public String getMatchPhase() { return matchPhase; }
    public void setMatchPhase(String matchPhase) { this.matchPhase = matchPhase; }
    public String getStatusProvider() { return statusProvider; }
    public void setStatusProvider(String statusProvider) { this.statusProvider = statusProvider; }
    public Instant getStatusObservedAt() { return statusObservedAt; }
    public void setStatusObservedAt(Instant statusObservedAt) { this.statusObservedAt = statusObservedAt; }
    public String getFormat() { return format; }
    public void setFormat(String format) { this.format = format; }
    public String getRawFormat() { return rawFormat; }
    public void setRawFormat(String rawFormat) { this.rawFormat = rawFormat; }
    public String getSeries() { return series; }
    public void setSeries(String series) { this.series = series; }
    public String getVenue() { return venue; }
    public void setVenue(String venue) { this.venue = venue; }
    public String getHeadline() { return headline; }
    public void setHeadline(String headline) { this.headline = headline; }
    public String getTeams() { return teams; }
    public void setTeams(String teams) { this.teams = teams; }
    public String getScore() { return score; }
    public void setScore(String score) { this.score = score; }
    public String getInnings() { return innings; }
    public void setInnings(String innings) { this.innings = innings; }
    public Boolean getScorecardAvailable() { return scorecardAvailable; }
    public void setScorecardAvailable(Boolean scorecardAvailable) { this.scorecardAvailable = scorecardAvailable; }
    public String getPrimaryProvider() { return primaryProvider; }
    public void setPrimaryProvider(String primaryProvider) { this.primaryProvider = primaryProvider; }
    public OffsetDateTime getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(OffsetDateTime scheduledAt) {
        this.scheduledAt = com.earthpulse.api.cricket.model.CricketTimeContract.normalizeUtc(scheduledAt);
    }
    public OffsetDateTime getActualStartAt() { return actualStartAt; }
    public void setActualStartAt(OffsetDateTime actualStartAt) {
        this.actualStartAt = com.earthpulse.api.cricket.model.CricketTimeContract.normalizeUtc(actualStartAt);
    }
    public String getVenueTimezone() { return venueTimezone; }
    public void setVenueTimezone(String venueTimezone) {
        this.venueTimezone = com.earthpulse.api.cricket.model.CricketTimeContract.normalizeVenueTimezone(venueTimezone);
    }
    public String getHomeTeamId() { return homeTeamId; }
    public void setHomeTeamId(String homeTeamId) { this.homeTeamId = homeTeamId; }
    public String getAwayTeamId() { return awayTeamId; }
    public void setAwayTeamId(String awayTeamId) { this.awayTeamId = awayTeamId; }
    public String getSeriesId() { return seriesId; }
    public void setSeriesId(String seriesId) { this.seriesId = seriesId; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public boolean isIndiaMatch() { return indiaMatch; }
    public void setIndiaMatch(boolean indiaMatch) { this.indiaMatch = indiaMatch; }
    public String getIndiaCategory() { return indiaCategory; }
    public void setIndiaCategory(String indiaCategory) { this.indiaCategory = indiaCategory; }
    public String getRound() { return round; }
    public void setRound(String round) { this.round = round; }
    public String getLinescore() { return linescore; }
    public void setLinescore(String linescore) { this.linescore = linescore; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
