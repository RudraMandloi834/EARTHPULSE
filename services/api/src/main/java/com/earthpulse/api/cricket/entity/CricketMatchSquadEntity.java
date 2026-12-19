package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * Provider-supplied squad for one match. Persisting the squad keeps public
 * reads database-first: no visitor request triggers a provider call.
 */
@Entity
@Table(name = "cricket_match_squads")
@IdClass(CricketMatchSquadEntity.PK.class)
public class CricketMatchSquadEntity {

    @Id
    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Id
    @Column(name = "provider", nullable = false, length = 20)
    private String provider;

    @Id
    @Column(name = "source", nullable = false, length = 32)
    private String source;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public static class PK implements Serializable {
        private String matchId;
        private String provider;
        private String source;

        public PK() { }

        public PK(String matchId, String provider, String source) {
            this.matchId = matchId;
            this.provider = provider;
            this.source = source;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return Objects.equals(matchId, pk.matchId)
                    && Objects.equals(provider, pk.provider)
                    && Objects.equals(source, pk.source);
        }

        @Override
        public int hashCode() {
            return Objects.hash(matchId, provider, source);
        }
    }
}
