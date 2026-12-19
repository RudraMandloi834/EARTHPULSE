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
@Table(name = "cricket_series_provider_mappings")
@IdClass(CricketSeriesProviderMappingEntity.PK.class)
public class CricketSeriesProviderMappingEntity {

    @Id
    @Column(name = "provider", nullable = false, length = 20)
    private String provider;

    @Id
    @Column(name = "provider_series_id", nullable = false, length = 255)
    private String providerSeriesId;

    @Column(name = "series_id", length = 64)
    private String seriesId;

    @Column(name = "season")
    private Integer season;

    @Column(name = "league_name", length = 255)
    private String leagueName;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderSeriesId() { return providerSeriesId; }
    public void setProviderSeriesId(String providerSeriesId) { this.providerSeriesId = providerSeriesId; }
    public String getSeriesId() { return seriesId; }
    public void setSeriesId(String seriesId) { this.seriesId = seriesId; }
    public Integer getSeason() { return season; }
    public void setSeason(Integer season) { this.season = season; }
    public String getLeagueName() { return leagueName; }
    public void setLeagueName(String leagueName) { this.leagueName = leagueName; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public static class PK implements Serializable {
        private String provider;
        private String providerSeriesId;

        public PK() {
        }

        public PK(String provider, String providerSeriesId) {
            this.provider = provider;
            this.providerSeriesId = providerSeriesId;
        }

        public String getProvider() { return provider; }
        public void setProvider(String provider) { this.provider = provider; }
        public String getProviderSeriesId() { return providerSeriesId; }
        public void setProviderSeriesId(String providerSeriesId) { this.providerSeriesId = providerSeriesId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return Objects.equals(provider, pk.provider) && Objects.equals(providerSeriesId, pk.providerSeriesId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(provider, providerSeriesId);
        }
    }
}
