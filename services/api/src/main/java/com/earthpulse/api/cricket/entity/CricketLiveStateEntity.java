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
@Table(name = "cricket_live_state")
@IdClass(CricketLiveStateEntity.PK.class)
public class CricketLiveStateEntity {

    @Id
    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Id
    @Column(name = "innings_id", nullable = false, length = 64)
    private String inningsId;

    @Column(name = "runs")
    private Integer runs;

    @Column(name = "wickets")
    private Integer wickets;

    @Column(name = "overs", length = 32)
    private String overs;

    @Column(name = "run_rate", length = 32)
    private String runRate;

    @Column(name = "target")
    private Integer target;

    @Column(name = "required_run_rate", length = 32)
    private String requiredRunRate;

    @Column(name = "match_status", length = 20)
    private String matchStatus;

    @Column(name = "match_phase", length = 20)
    private String matchPhase;

    @Column(name = "provider", length = 20)
    private String provider;

    @Column(name = "provider_recorded_at")
    private Instant providerRecordedAt;

    @Column(name = "fetched_at")
    private Instant fetchedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "data_availability", length = 32)
    private String dataAvailability;

    @Column(name = "innings_number")
    private Integer inningsNumber;

    @Column(name = "batting_team", length = 255)
    private String battingTeam;

    @Column(name = "dls_target")
    private Integer dlsTarget;

    @Column(name = "result_method", length = 128)
    private String resultMethod;

    public String getMatchId() { return matchId; }
    public void setMatchId(String matchId) { this.matchId = matchId; }
    public String getInningsId() { return inningsId; }
    public void setInningsId(String inningsId) { this.inningsId = inningsId; }
    public Integer getRuns() { return runs; }
    public void setRuns(Integer runs) { this.runs = runs; }
    public Integer getWickets() { return wickets; }
    public void setWickets(Integer wickets) { this.wickets = wickets; }
    public String getOvers() { return overs; }
    public void setOvers(String overs) { this.overs = overs; }
    public String getRunRate() { return runRate; }
    public void setRunRate(String runRate) { this.runRate = runRate; }
    public Integer getTarget() { return target; }
    public void setTarget(Integer target) { this.target = target; }
    public String getRequiredRunRate() { return requiredRunRate; }
    public void setRequiredRunRate(String requiredRunRate) { this.requiredRunRate = requiredRunRate; }
    public String getMatchStatus() { return matchStatus; }
    public void setMatchStatus(String matchStatus) { this.matchStatus = matchStatus; }
    public String getMatchPhase() { return matchPhase; }
    public void setMatchPhase(String matchPhase) { this.matchPhase = matchPhase; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public Instant getProviderRecordedAt() { return providerRecordedAt; }
    public void setProviderRecordedAt(Instant providerRecordedAt) { this.providerRecordedAt = providerRecordedAt; }
    public Instant getFetchedAt() { return fetchedAt; }
    public void setFetchedAt(Instant fetchedAt) { this.fetchedAt = fetchedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public String getDataAvailability() { return dataAvailability; }
    public void setDataAvailability(String dataAvailability) { this.dataAvailability = dataAvailability; }
    public Integer getInningsNumber() { return inningsNumber; }
    public void setInningsNumber(Integer inningsNumber) { this.inningsNumber = inningsNumber; }
    public String getBattingTeam() { return battingTeam; }
    public void setBattingTeam(String battingTeam) { this.battingTeam = battingTeam; }
    public Integer getDlsTarget() { return dlsTarget; }
    public void setDlsTarget(Integer dlsTarget) { this.dlsTarget = dlsTarget; }
    public String getResultMethod() { return resultMethod; }
    public void setResultMethod(String resultMethod) { this.resultMethod = resultMethod; }

    public static class PK implements Serializable {
        private String matchId;
        private String inningsId;

        public PK() {
        }

        public PK(String matchId, String inningsId) {
            this.matchId = matchId;
            this.inningsId = inningsId;
        }

        public String getMatchId() { return matchId; }
        public void setMatchId(String matchId) { this.matchId = matchId; }
        public String getInningsId() { return inningsId; }
        public void setInningsId(String inningsId) { this.inningsId = inningsId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PK pk)) return false;
            return Objects.equals(matchId, pk.matchId) && Objects.equals(inningsId, pk.inningsId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(matchId, inningsId);
        }
    }
}
