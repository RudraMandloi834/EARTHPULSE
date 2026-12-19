package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "cricket_team_provider_mappings")
@IdClass(CricketTeamProviderMappingEntity.PK.class)
public class CricketTeamProviderMappingEntity {

    @Id
    @Column(name = "provider", nullable = false, length = 20)
    private String provider;

    @Id
    @Column(name = "provider_team_id", nullable = false, length = 255)
    private String providerTeamId;

    @Column(name = "team_id", nullable = false, length = 64)
    private String teamId;

    @Column(name = "provider_team_name", length = 255)
    private String providerTeamName;

    @Column(name = "provider_short_name", length = 32)
    private String providerShortName;

    @Column(name = "logo_url", length = 500)
    private String logoUrl;

    @Column(name = "confidence", nullable = false)
    private double confidence = 1.0;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderTeamId() { return providerTeamId; }
    public void setProviderTeamId(String providerTeamId) { this.providerTeamId = providerTeamId; }
    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }
    public String getProviderTeamName() { return providerTeamName; }
    public void setProviderTeamName(String providerTeamName) { this.providerTeamName = providerTeamName; }
    public String getProviderShortName() { return providerShortName; }
    public void setProviderShortName(String providerShortName) { this.providerShortName = providerShortName; }
    public String getLogoUrl() { return logoUrl; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public static class PK implements Serializable {
        private String provider;
        private String providerTeamId;

        public PK() {
        }

        public PK(String provider, String providerTeamId) {
            this.provider = provider;
            this.providerTeamId = providerTeamId;
        }

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getProviderTeamId() { return providerTeamId; }
        public void setProviderTeamId(String providerTeamId) { this.providerTeamId = providerTeamId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return Objects.equals(provider, pk.provider) && Objects.equals(providerTeamId, pk.providerTeamId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(provider, providerTeamId);
        }
    }
}
