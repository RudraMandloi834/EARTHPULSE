package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "cricket_discrepancies")
public class CricketDiscrepancyEntity {

    @Id
    @Column(name = "id", nullable = false, length = 64)
    private String id;

    @Column(name = "match_id", length = 64)
    private String matchId;

    @Column(name = "field", length = 100)
    private String field;

    @Column(name = "provider_a", length = 20)
    private String providerA;

    @Column(name = "provider_b", length = 20)
    private String providerB;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private String details;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt = Instant.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public String getField() { return field; }
    public void setField(String field) { this.field = field; }
    public String getProviderA() { return providerA; }
    public void setProviderA(String providerA) { this.providerA = providerA; }
    public String getProviderB() { return providerB; }
    public void setProviderB(String providerB) { this.providerB = providerB; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public Instant getRecordedAt() { return recordedAt; }
    public void setRecordedAt(Instant recordedAt) { this.recordedAt = recordedAt; }
}
