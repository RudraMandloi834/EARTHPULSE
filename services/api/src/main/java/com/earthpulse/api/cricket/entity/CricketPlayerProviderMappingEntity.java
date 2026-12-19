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
@Table(name = "cricket_player_provider_mappings")
@IdClass(CricketPlayerProviderMappingEntity.PK.class)
public class CricketPlayerProviderMappingEntity {

    @Id
    @Column(name = "provider", nullable = false, length = 20)
    private String provider;

    @Id
    @Column(name = "provider_player_id", nullable = false, length = 255)
    private String providerPlayerId;

    @Column(name = "player_id", nullable = false, length = 64)
    private String playerId;

    @Column(name = "provider_name", length = 255)
    private String providerName;

    @Column(name = "team_id", length = 64)
    private String teamId;

    @Column(name = "confidence", nullable = false)
    private double confidence = 1.0;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderPlayerId() { return providerPlayerId; }
    public void setProviderPlayerId(String providerPlayerId) { this.providerPlayerId = providerPlayerId; }
    public String getPlayerId() { return playerId; }
    public void setPlayerId(String playerId) { this.playerId = playerId; }
    public String getProviderName() { return providerName; }
    public void setProviderName(String providerName) { this.providerName = providerName; }
    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public static class PK implements Serializable {
        private String provider;
        private String providerPlayerId;

        public PK() { }

        public PK(String provider, String providerPlayerId) {
            this.provider = provider;
            this.providerPlayerId = providerPlayerId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return Objects.equals(provider, pk.provider)
                    && Objects.equals(providerPlayerId, pk.providerPlayerId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(provider, providerPlayerId);
        }
    }
}
