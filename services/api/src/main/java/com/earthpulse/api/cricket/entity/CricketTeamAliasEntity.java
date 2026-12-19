package com.earthpulse.api.cricket.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cricket_team_aliases")
public class CricketTeamAliasEntity {

    @Id
    @Column(name = "alias_key", nullable = false, length = 255)
    private String aliasKey;

    @Column(name = "raw_alias", nullable = false, length = 255)
    private String rawAlias;

    @Column(name = "team_id", nullable = false, length = 64)
    private String teamId;

    @Column(name = "alias_source", nullable = false, length = 32)
    private String aliasSource = "SEED";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public String getAliasKey() { return aliasKey; }
    public void setAliasKey(String aliasKey) { this.aliasKey = aliasKey; }
    public String getRawAlias() { return rawAlias; }
    public void setRawAlias(String rawAlias) { this.rawAlias = rawAlias; }
    public String getTeamId() { return teamId; }
    public void setTeamId(String teamId) { this.teamId = teamId; }
    public String getAliasSource() { return aliasSource; }
    public void setAliasSource(String aliasSource) { this.aliasSource = aliasSource; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
