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

@Entity
@Table(name = "cricket_standings")
@IdClass(CricketStandingEntity.PK.class)
public class CricketStandingEntity {

    @Id
    @Column(name = "league_id", nullable = false, length = 64)
    private String leagueId;

    @Id
    @Column(name = "season", nullable = false)
    private int season;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "standings", columnDefinition = "jsonb")
    private String standings;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public String getLeagueId() { return leagueId; }
    public void setLeagueId(String leagueId) { this.leagueId = leagueId; }
    public int getSeason() { return season; }
    public void setSeason(int season) { this.season = season; }
    public String getStandings() { return standings; }
    public void setStandings(String standings) { this.standings = standings; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }

    public static class PK implements Serializable {
        private String leagueId;
        private int season;

        public PK() {
        }

        public PK(String leagueId, int season) {
            this.leagueId = leagueId;
            this.season = season;
        }

        public String getLeagueId() { return leagueId; }
        public void setLeagueId(String leagueId) { this.leagueId = leagueId; }
        public int getSeason() { return season; }
        public void setSeason(int season) { this.season = season; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return season == pk.season && Objects.equals(leagueId, pk.leagueId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(leagueId, season);
        }
    }
}
