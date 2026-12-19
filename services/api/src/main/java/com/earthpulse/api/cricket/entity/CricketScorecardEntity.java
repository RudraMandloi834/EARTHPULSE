package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "cricket_scorecards")
public class CricketScorecardEntity {

    @Id
    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "availability", length = 32)
    private String availability;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "innings", columnDefinition = "jsonb")
    private String innings;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public String getAvailability() { return availability; }
    public void setAvailability(String availability) { this.availability = availability; }
    public String getInnings() { return innings; }
    public void setInnings(String innings) { this.innings = innings; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
