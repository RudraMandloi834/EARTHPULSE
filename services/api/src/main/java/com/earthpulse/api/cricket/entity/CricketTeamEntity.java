package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cricket_teams")
public class CricketTeamEntity {

    @Id
    @Column(name = "id", nullable = false, length = 64)
    private String id;

    @Column(name = "canonical_name", nullable = false, length = 255)
    private String canonicalName;

    @Column(name = "normalized_key", nullable = false, length = 255)
    private String normalizedKey;

    @Column(name = "short_name", length = 32)
    private String shortName;

    @Column(name = "country_code", length = 16)
    private String countryCode;

    @Column(name = "gender", nullable = false, length = 16)
    private String gender = "UNKNOWN";

    @Column(name = "age_group", nullable = false, length = 16)
    private String ageGroup = "SENIOR";

    @Column(name = "team_scope", nullable = false, length = 24)
    private String teamScope = "UNKNOWN";

    @Column(name = "is_india_team", nullable = false)
    private boolean indiaTeam;

    @Column(name = "logo_url", length = 500)
    private String logoUrl;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getCanonicalName() { return canonicalName; }
    public void setCanonicalName(String canonicalName) { this.canonicalName = canonicalName; }
    public String getNormalizedKey() { return normalizedKey; }
    public void setNormalizedKey(String normalizedKey) { this.normalizedKey = normalizedKey; }
    public String getShortName() { return shortName; }
    public void setShortName(String shortName) { this.shortName = shortName; }
    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getAgeGroup() { return ageGroup; }
    public void setAgeGroup(String ageGroup) { this.ageGroup = ageGroup; }
    public String getTeamScope() { return teamScope; }
    public void setTeamScope(String teamScope) { this.teamScope = teamScope; }
    public boolean isIndiaTeam() { return indiaTeam; }
    public void setIndiaTeam(boolean indiaTeam) { this.indiaTeam = indiaTeam; }
    public String getLogoUrl() { return logoUrl; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
