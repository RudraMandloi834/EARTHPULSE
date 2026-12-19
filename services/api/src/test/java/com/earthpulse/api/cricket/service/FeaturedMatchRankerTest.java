package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.FeaturedLifecycle;
import com.earthpulse.api.cricket.service.FeaturedMatchRanker.FeaturedCandidate;
import com.earthpulse.api.cricket.service.FeaturedMatchRanker.RankedFeaturedCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure ranking-engine tests for the approved featured-match specification
 * ({@code docs/featured-countdown/PHASE1_AUDIT_AND_RANKING_SPEC.md}). No Spring,
 * no database, no clock — every case passes an explicit {@code now}.
 */
class FeaturedMatchRankerTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    // ------------------------------------------------------------------
    // Builders
    // ------------------------------------------------------------------

    private static OffsetDateTime at(Duration offsetFromNow) {
        return NOW.plus(offsetFromNow).atOffset(ZoneOffset.UTC);
    }

    private static FeaturedCandidate candidate(String matchId,
                                               CricketMatchStatus status,
                                               OffsetDateTime scheduledAt,
                                               String series,
                                               String scope,
                                               String category,
                                               boolean indiaMatch,
                                               String indiaCategory) {
        return new FeaturedCandidate(
                matchId,
                "BIGBALLS",
                "BIGBALLS",
                status,
                scheduledAt,
                NOW.minusSeconds(60),
                NOW.minusSeconds(3600),
                CricketMatchFormat.ODI,
                series,
                "series-" + matchId,
                "Venue " + matchId,
                "Home " + matchId + " vs Away " + matchId,
                category,
                scope,
                indiaMatch,
                indiaCategory,
                "team-a-" + matchId,
                "team-b-" + matchId,
                "Home " + matchId,
                "Away " + matchId,
                null,
                null,
                null);
    }

    private static FeaturedCandidate indiaOdi(String matchId, Duration offsetFromNow) {
        return candidate(matchId, CricketMatchStatus.SCHEDULED, at(offsetFromNow),
                "Sri Lanka tour of India", "INTERNATIONAL", "MENS", true, "MENS_INTERNATIONAL");
    }

    private static FeaturedCandidate domesticT20(String matchId, Duration offsetFromNow) {
        return candidate(matchId, CricketMatchStatus.SCHEDULED, at(offsetFromNow),
                "Vijay Hazare Trophy", "DOMESTIC", "MENS", true, "DOMESTIC_INDIA");
    }

    private static List<RankedFeaturedCandidate> rank(FeaturedCandidate... candidates) {
        return FeaturedMatchRanker.rankCandidates(List.of(candidates), NOW);
    }

    // ------------------------------------------------------------------
    // Tiers
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Importance tiers derived from verified metadata only")
    class Tiers {

        @Test
        @DisplayName("India men's international is tier 1 (weight 100)")
        void indiaMensInternational() {
            RankedFeaturedCandidate ranked = rank(indiaOdi("m1", Duration.ofHours(20))).get(0);
            assertThat(ranked.ranking().tier()).isEqualTo(FeaturedMatchRanker.TIER_INDIA_SENIOR_INTERNATIONAL);
            assertThat(ranked.ranking().tierWeight()).isEqualTo(100);
        }

        @Test
        @DisplayName("India women's international is also tier 1")
        void indiaWomensInternational() {
            FeaturedCandidate candidate = candidate("w1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "India Women tour of South Africa", "INTERNATIONAL", "WOMENS", true, "WOMENS_INTERNATIONAL");
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_INDIA_SENIOR_INTERNATIONAL);
        }

        @Test
        @DisplayName("Major international tournament (non-India) is tier 2")
        void majorTournament() {
            FeaturedCandidate candidate = candidate("t1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC T20 World Cup", "INTERNATIONAL", "MENS", false, null);
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.ranking().tier()).isEqualTo(FeaturedMatchRanker.TIER_MAJOR_INTERNATIONAL_TOURNAMENT);
            assertThat(ranked.ranking().tierWeight()).isEqualTo(96);
        }

        @Test
        @DisplayName("Qualifier play-offs are other internationals, never promoted as the main event")
        void qualifierNotMajorTournament() {
            FeaturedCandidate candidate = candidate("q1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC Cricket World Cup Qualifier Play-off", "INTERNATIONAL", "UNKNOWN", false, null);
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_OTHER_INTERNATIONAL);
        }

        @Test
        @DisplayName("Non-India women's international is tier 5")
        void womensInternational() {
            FeaturedCandidate candidate = candidate("wi1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Pakistan Women tour of West Indies", "INTERNATIONAL", "WOMENS", false, null);
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.ranking().tier()).isEqualTo(FeaturedMatchRanker.TIER_WOMENS_INTERNATIONAL);
            assertThat(ranked.ranking().tierWeight()).isEqualTo(82);
        }

        @Test
        @DisplayName("India U19 and India A are tier 6, not tier 1")
        void indiaYouthAndATeam() {
            FeaturedCandidate u19 = candidate("u1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "India Under-19s tour", "INTERNATIONAL", "MENS", true, "YOUTH_U19");
            FeaturedCandidate indiaA = candidate("a1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "India A in Nepal", "INTERNATIONAL", "MENS", true, "INDIA_A");
            assertThat(rank(u19).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_U19_OR_A_TEAM_INTERNATIONAL);
            assertThat(rank(indiaA).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_U19_OR_A_TEAM_INTERNATIONAL);
        }

        @Test
        @DisplayName("Non-India U19 international via canonical team age group")
        void nonIndiaU19ViaTeamAgeGroup() {
            FeaturedCandidate base = candidate("u2", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "England Under-19s in Pakistan", "INTERNATIONAL", "UNKNOWN", false, null);
            FeaturedCandidate candidate = new FeaturedCandidate(
                    base.matchId(), base.provider(), base.primaryProvider(), base.effectiveStatus(),
                    base.scheduledAt(), base.updatedAt(), base.createdAt(), base.format(), base.series(),
                    base.seriesId(), base.venue(), base.headline(), base.category(), base.scope(),
                    base.indiaMatch(), base.indiaCategory(), base.homeTeamId(), base.awayTeamId(),
                    base.homeTeamName(), base.awayTeamName(),
                    "U19", "U19", base.verifiedStage());
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_U19_OR_A_TEAM_INTERNATIONAL);
        }

        @Test
        @DisplayName("Non-India women's international is promoted when team names carry women's evidence")
        void nonIndiaWomensInternationalViaTeamName() {
            FeaturedCandidate base = candidate("w2", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Bilateral Series", "INTERNATIONAL", "UNKNOWN", false, null);
            FeaturedCandidate candidate = new FeaturedCandidate(
                    base.matchId(), base.provider(), base.primaryProvider(), base.effectiveStatus(),
                    base.scheduledAt(), base.updatedAt(), base.createdAt(), base.format(), base.series(),
                    base.seriesId(), base.venue(), base.headline(), base.category(), base.scope(),
                    base.indiaMatch(), base.indiaCategory(), base.homeTeamId(), base.awayTeamId(),
                    "South Africa Women", "Pakistan Women", null, null, base.verifiedStage());
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.ranking().tier()).isEqualTo(FeaturedMatchRanker.TIER_WOMENS_INTERNATIONAL);
            assertThat(ranked.ranking().tierWeight())
                    .isEqualTo(FeaturedMatchRanker.WEIGHT_WOMENS_INTERNATIONAL);
        }

        @Test
        @DisplayName("An uncertain UNKNOWN international without women's evidence is never promoted")
        void uncertainUnknownInternationalStaysOther() {
            FeaturedCandidate candidate = candidate("w3", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Bilateral Series", "INTERNATIONAL", "UNKNOWN", false, null);
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_OTHER_INTERNATIONAL);
        }

        @Test
        @DisplayName("Women's evidence requires an explicit gender word, never a format keyword")
        void womensEvidenceIsWordBoundaryOnly() {
            assertThat(FeaturedMatchRanker.hasWomensEvidence("South Africa Women")).isTrue();
            assertThat(FeaturedMatchRanker.hasWomensEvidence("AUS-W vs IND-W")).isFalse();
            assertThat(FeaturedMatchRanker.hasWomensEvidence("Women's T20 Challenge")).isTrue();
            assertThat(FeaturedMatchRanker.hasWomensEvidence("T20 World Cup")).isFalse();
            assertThat(FeaturedMatchRanker.hasWomensEvidence(null)).isFalse();
        }

        @Test
        @DisplayName("Other international and verified domestic/franchise tiers")
        void otherInternationalAndDomestic() {
            FeaturedCandidate otherIntl = candidate("o1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Bhutan Tri-Nation T20I Series", "INTERNATIONAL", "UNKNOWN", false, null);
            assertThat(rank(otherIntl).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_OTHER_INTERNATIONAL);

            assertThat(rank(domesticT20("d1", Duration.ofHours(20))).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_VERIFIED_DOMESTIC_FRANCHISE);

            FeaturedCandidate franchise = candidate("f1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Indian Street Premier League", "FRANCHISE", "MENS", true, "FRANCHISE_INDIA");
            assertThat(rank(franchise).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_VERIFIED_DOMESTIC_FRANCHISE);
        }

        @Test
        @DisplayName("India classification takes precedence when a tournament token also matches")
        void indiaPrecedenceOverTournamentToken() {
            FeaturedCandidate candidate = candidate("wt1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC Cricket World Cup", "INTERNATIONAL", "MENS", true, "MENS_INTERNATIONAL");
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_INDIA_SENIOR_INTERNATIONAL);
        }
    }

    @Nested
    @DisplayName("Finals and knockouts only when verified")
    class VerifiedStage {

        @Test
        @DisplayName("A 'Final' series name alone is never promoted to the final tier")
        void finalRequiresVerifiedStage() {
            FeaturedCandidate candidate = candidate("nf1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC T20 World Cup Final", "INTERNATIONAL", "MENS", false, null);
            assertThat(rank(candidate).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_MAJOR_INTERNATIONAL_TOURNAMENT);
        }

        @Test
        @DisplayName("Verified FINAL and KNOCKOUT stages activate their tiers")
        void verifiedStagesActivate() {
            FeaturedCandidate finalBase = candidate("vf1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC Champions Trophy", "INTERNATIONAL", "MENS", false, null);
            FeaturedCandidate verifiedFinal = withStage(finalBase, FeaturedMatchRanker.STAGE_FINAL);
            FeaturedCandidate verifiedKnockout = withStage(finalBase, FeaturedMatchRanker.STAGE_KNOCKOUT);

            assertThat(rank(verifiedFinal).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_VERIFIED_FINAL_OR_SEMI_FINAL);
            assertThat(rank(verifiedFinal).get(0).ranking().tierWeight()).isEqualTo(94);
            assertThat(rank(verifiedKnockout).get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_VERIFIED_TOURNAMENT_KNOCKOUT);
            assertThat(rank(verifiedKnockout).get(0).ranking().tierWeight()).isEqualTo(92);
        }

        @Test
        @DisplayName("A verified final outranks a verified knockout under equal timing")
        void finalOutranksKnockout() {
            FeaturedCandidate knockout = withStage(candidate("vf-ko", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), "ICC Champions Trophy", "INTERNATIONAL", "MENS", false, null),
                    FeaturedMatchRanker.STAGE_KNOCKOUT);
            FeaturedCandidate finalMatch = withStage(candidate("vf-final", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), "ICC Champions Trophy", "INTERNATIONAL", "MENS", false, null),
                    FeaturedMatchRanker.STAGE_FINAL);
            List<RankedFeaturedCandidate> ranked = rank(knockout, finalMatch);
            assertThat(ranked.get(0).ranking().tier())
                    .isEqualTo(FeaturedMatchRanker.TIER_VERIFIED_FINAL_OR_SEMI_FINAL);
        }

        private FeaturedCandidate withStage(FeaturedCandidate base, String stage) {
            return new FeaturedCandidate(
                    base.matchId(), base.provider(), base.primaryProvider(), base.effectiveStatus(),
                    base.scheduledAt(), base.updatedAt(), base.createdAt(), base.format(), base.series(),
                    base.seriesId(), base.venue(), base.headline(), base.category(), base.scope(),
                    base.indiaMatch(), base.indiaCategory(), base.homeTeamId(), base.awayTeamId(),
                    base.homeTeamName(), base.awayTeamName(), base.homeTeamAgeGroup(), base.awayTeamAgeGroup(),
                    stage);
        }
    }

    // ------------------------------------------------------------------
    // Timing
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Lifecycle timing bonuses")
    class Timing {

        @Test
        @DisplayName("Verified live earns the largest bonus and LIVE_NOW lifecycle")
        void verifiedLive() {
            FeaturedCandidate candidate = new FeaturedCandidate(
                    "live1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.LIVE,
                    at(Duration.ofHours(-1)), NOW.minusSeconds(30), NOW.minusSeconds(7200),
                    CricketMatchFormat.T20, "Big Bash League", "series-live1", "Docklands",
                    "Brisbane Heat vs Sydney Sixers", "MENS", "DOMESTIC", false, null,
                    "team-bh", "team-ss", "Brisbane Heat", "Sydney Sixers", null, null, null);
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.ranking().timingBonus()).isEqualTo(20);
            assertThat(ranked.lifecycle()).isEqualTo(FeaturedLifecycle.LIVE_NOW);
        }

        @Test
        @DisplayName("Awaiting confirmation: start passed, still verified SCHEDULED")
        void awaitingConfirmation() {
            FeaturedCandidate candidate = indiaOdi("aw1", Duration.ofMinutes(-30));
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.ranking().timingBonus()).isEqualTo(18);
            assertThat(ranked.lifecycle()).isEqualTo(FeaturedLifecycle.AWAITING_CONFIRMATION);
        }

        @Test
        @DisplayName("Starting soon, today, near, week, fortnight and far buckets")
        void upcomingBuckets() {
            assertThat(rank(indiaOdi("b1", Duration.ofMinutes(30))).get(0).ranking().timingBonus()).isEqualTo(15);
            assertThat(rank(indiaOdi("b2", Duration.ofHours(5))).get(0).ranking().timingBonus()).isEqualTo(12);
            assertThat(rank(indiaOdi("b3", Duration.ofHours(20))).get(0).ranking().timingBonus()).isEqualTo(9);
            assertThat(rank(indiaOdi("b4", Duration.ofHours(48))).get(0).ranking().timingBonus()).isEqualTo(6);
            assertThat(rank(indiaOdi("b5", Duration.ofDays(5))).get(0).ranking().timingBonus()).isEqualTo(3);
            assertThat(rank(indiaOdi("b6", Duration.ofDays(10))).get(0).ranking().timingBonus()).isEqualTo(1);
            assertThat(rank(indiaOdi("b7", Duration.ofDays(20))).get(0).ranking().timingBonus()).isEqualTo(0);
            assertThat(rank(indiaOdi("b1", Duration.ofMinutes(30))).get(0).lifecycle())
                    .isEqualTo(FeaturedLifecycle.STARTING_SOON);
            assertThat(rank(indiaOdi("b3", Duration.ofHours(20))).get(0).lifecycle())
                    .isEqualTo(FeaturedLifecycle.UPCOMING);
        }
    }

    // ------------------------------------------------------------------
    // Ordering and tie-breaking
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Deterministic ordering")
    class Ordering {

        @Test
        @DisplayName("Timing matters: near-term tournament final beats a distant routine India fixture")
        void timingBeatsDistance() {
            FeaturedCandidate distantIndia = indiaOdi("ind-far", Duration.ofDays(20));
            FeaturedCandidate nearFinal = candidate("wc-final", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "ICC Cricket World Cup", "INTERNATIONAL", "MENS", false, null);
            List<RankedFeaturedCandidate> ranked = rank(nearFinal, distantIndia);
            assertThat(ranked.get(0).candidate().matchId()).isEqualTo("wc-final");
        }

        @Test
        @DisplayName("Hierarchy still holds inside comparable timing windows")
        void indiaBeatsOtherInternationalSameDay() {
            FeaturedCandidate india = indiaOdi("ind", Duration.ofHours(20));
            FeaturedCandidate other = candidate("oth", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(19)),
                    "Bhutan Tri-Nation T20I Series", "INTERNATIONAL", "UNKNOWN", false, null);
            assertThat(rank(other, india).get(0).candidate().matchId()).isEqualTo("ind");
        }

        @Test
        @DisplayName("Equal score and tier: earliest start wins")
        void earliestStartTieBreak() {
            FeaturedCandidate early = indiaOdi("z-early", Duration.ofHours(10));
            FeaturedCandidate late = indiaOdi("a-late", Duration.ofHours(20));
            assertThat(rank(late, early).get(0).candidate().matchId()).isEqualTo("z-early");
        }

        @Test
        @DisplayName("Full tie: lexicographically smaller match id wins, stably")
        void idTieBreak() {
            FeaturedCandidate first = indiaOdi("b-same-time", Duration.ofHours(20));
            FeaturedCandidate second = indiaOdi("a-same-time", Duration.ofHours(20));
            List<RankedFeaturedCandidate> ranked = rank(first, second);
            assertThat(ranked.get(0).candidate().matchId()).isEqualTo("a-same-time");
            assertThat(rank(second, first).get(0).candidate().matchId()).isEqualTo("a-same-time");
        }

        @Test
        @DisplayName("Equal score, different tiers: stronger tier wins")
        void tierTieBreak() {
            FeaturedCandidate india = indiaOdi("ind", Duration.ofDays(20));
            FeaturedCandidate women = candidate("wi", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Bangladesh Women tour of New Zealand", "INTERNATIONAL", "WOMENS", false, null);
            assertThat(rank(women, india).get(0).candidate().matchId()).isEqualTo("ind");
        }
    }

    // ------------------------------------------------------------------
    // Eligibility
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Eligibility guards")
    class Eligibility {

        @Test
        @DisplayName("Missing and unparseable schedules are excluded")
        void missingSchedule() {
            FeaturedCandidate missing = new FeaturedCandidate(
                    "ns1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    null, NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "Sri Lanka tour of India", "s1", "Venue",
                    "Sri Lanka vs India", "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL",
                    "h", "a", "Sri Lanka", "India", null, null, null);
            assertThat(rank(missing)).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(missing, NOW)).isEqualTo("missing_schedule");
        }

        @Test
        @DisplayName("Beyond-horizon and overdue scheduled fixtures are excluded")
        void horizonAndOverdue() {
            assertThat(rank(indiaOdi("far", Duration.ofDays(40)))).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(indiaOdi("far", Duration.ofDays(40)), NOW))
                    .isEqualTo("beyond_horizon");
            assertThat(rank(indiaOdi("overdue", Duration.ofHours(-3)))).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(indiaOdi("overdue", Duration.ofHours(-3)), NOW))
                    .isEqualTo("overdue_schedule");
        }

        @Test
        @DisplayName("Terminal statuses (incl. postponed) never qualify, even with future schedules")
        void terminalExcluded() {
            for (CricketMatchStatus status : List.of(
                    CricketMatchStatus.COMPLETED, CricketMatchStatus.ABANDONED,
                    CricketMatchStatus.CANCELLED, CricketMatchStatus.POSTPONED,
                    CricketMatchStatus.NO_RESULT)) {
                FeaturedCandidate candidate = candidate("term-" + status, status, at(Duration.ofHours(20)),
                        "Sri Lanka tour of India", "INTERNATIONAL", "MENS", true, "MENS_INTERNATIONAL");
                assertThat(rank(candidate)).as("status %s", status).isEmpty();
                assertThat(FeaturedMatchRanker.exclusionReason(candidate, NOW))
                        .as("status %s", status)
                        .isEqualTo("terminal_status_" + status.name());
            }
            FeaturedCandidate unknown = candidate("unk", CricketMatchStatus.UNKNOWN, at(Duration.ofHours(20)),
                    "Sri Lanka tour of India", "INTERNATIONAL", "MENS", true, "MENS_INTERNATIONAL");
            assertThat(rank(unknown)).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(unknown, NOW)).isEqualTo("unknown_status");
        }

        @Test
        @DisplayName("Stale LIVE anomalies are excluded: future-scheduled live and stale refreshes")
        void staleLiveAnomalies() {
            FeaturedCandidate futureLive = new FeaturedCandidate(
                    "fl1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.LIVE,
                    at(Duration.ofHours(12)), NOW.minusSeconds(30), NOW.minusSeconds(7200),
                    CricketMatchFormat.FIRST_CLASS, "Plunket Shield", "s-fl", "Basin Reserve",
                    "Otago vs Northern Districts", "MENS", "DOMESTIC", false, null,
                    "h-fl", "a-fl", "Otago", "Northern Districts", null, null, null);
            assertThat(rank(futureLive)).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(futureLive, NOW))
                    .isEqualTo("unverified_live_future_schedule");

            FeaturedCandidate staleLive = new FeaturedCandidate(
                    "sl1", "HIGHLIGHTLY", "HIGHLIGHTLY", CricketMatchStatus.LIVE,
                    at(Duration.ofHours(-2)), NOW.minus(Duration.ofHours(3)), NOW.minusSeconds(7200),
                    CricketMatchFormat.ODI, "ICC CWC Challenge League", "s-sl", "Kuala Lumpur",
                    "Uganda vs Italy", "MENS", "INTERNATIONAL", false, null,
                    "h-sl", "a-sl", "Uganda", "Italy", null, null, null);
            assertThat(rank(staleLive)).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(staleLive, NOW))
                    .isEqualTo("unverified_live_stale");
        }

        @Test
        @DisplayName("Tournament placeholders and unresolved teams are excluded")
        void placeholdersAndUnresolved() {
            FeaturedCandidate slot = candidate("slot1", CricketMatchStatus.SCHEDULED, at(Duration.ofDays(10)),
                    "ODI Cricket", "TOURNAMENT_SLOT", "UNKNOWN", false, null);
            assertThat(rank(slot)).isEmpty();

            FeaturedCandidate tbc = new FeaturedCandidate(
                    "tbc1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofDays(10)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "ODI Cricket", "s-tbc", "Pune",
                    "Tbc (qualifier A) vs India", "MENS", "INTERNATIONAL", false, null,
                    "h-tbc", "a-tbc", "Tbc (qualifier A)", "India", null, null, null);
            assertThat(rank(tbc)).isEmpty();

            FeaturedCandidate unresolved = new FeaturedCandidate(
                    "un1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "ODI Cricket", "s-un", "Pune",
                    "Team A vs Team B", "MENS", "INTERNATIONAL", false, null,
                    null, "a-un", "Team A", "Team B", null, null, null);
            assertThat(rank(unresolved)).isEmpty();
        }

        @Test
        @DisplayName("Unclassified scope never enters the pool (no invented importance)")
        void unclassifiedScopeExcluded() {
            FeaturedCandidate unknownScope = candidate("us1", CricketMatchStatus.SCHEDULED, at(Duration.ofHours(20)),
                    "Bhutan Tri-Nation T20I Series", "UNKNOWN", "UNKNOWN", false, null);
            assertThat(rank(unknownScope)).isEmpty();
            assertThat(FeaturedMatchRanker.exclusionReason(unknownScope, NOW))
                    .isEqualTo("unclassified_scope");
        }

        @Test
        @DisplayName("Live within future tolerance and fresh updates qualifies as LIVE_NOW")
        void liveWithinTolerance() {
            FeaturedCandidate candidate = new FeaturedCandidate(
                    "live-ok", "BIGBALLS", "BIGBALLS", CricketMatchStatus.LIVE,
                    at(Duration.ofMinutes(10)), NOW.minusSeconds(30), NOW.minusSeconds(7200),
                    CricketMatchFormat.ODI, "Sri Lanka tour of India", "s-lo", "Bengaluru",
                    "Sri Lanka vs India", "MENS", "INTERNATIONAL", true, "MENS_INTERNATIONAL",
                    "h-lo", "a-lo", "Sri Lanka", "India", null, null, null);
            RankedFeaturedCandidate ranked = rank(candidate).get(0);
            assertThat(ranked.lifecycle()).isEqualTo(FeaturedLifecycle.LIVE_NOW);
        }
    }

    // ------------------------------------------------------------------
    // Duplicate suppression
    // ------------------------------------------------------------------

    @Nested
    @DisplayName("Conservative duplicate suppression")
    class Duplicates {

        private FeaturedCandidate sameProviderRow(String matchId, String series, CricketMatchFormat format,
                                                  Duration offset, String homeName, String awayName,
                                                  String homeId, String awayId) {
            return new FeaturedCandidate(
                    matchId, "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(offset), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    format, series, "series-" + matchId, null,
                    homeName + " vs " + awayName, "WOMENS", "INTERNATIONAL", true, "WOMENS_INTERNATIONAL",
                    homeId, awayId, homeName, awayName, null, null, null);
        }

        @Test
        @DisplayName("Audit example: three identical same-provider rows collapse to one")
        void railwaysTripleCollapsed() {
            FeaturedCandidate first = sameProviderRow("rly-1",
                    "Vijay Hazare Trophy", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "Railways", "Baroda", "team-rly", "team-bar");
            FeaturedCandidate second = sameProviderRow("rly-2",
                    "Vijay Hazare Trophy", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "Railways", "Baroda", "team-rly", "team-bar");
            FeaturedCandidate third = sameProviderRow("rly-3",
                    "Vijay Hazare Trophy", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "Railways", "Baroda", "team-rly", "team-bar");
            assertThat(rank(first, second, third)).hasSize(1);
        }

        @Test
        @DisplayName("Audit example: same-provider group with mixed null formats keeps the ODI row")
        void nullFormatDuplicateCollapsesToInformativeRow() {
            FeaturedCandidate withFormat = sameProviderRow("saw-1",
                    "India Women tour of South Africa", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "South Africa Women", "India Women", "team-saw", "team-inw");
            FeaturedCandidate withoutFormat = new FeaturedCandidate(
                    "saw-2", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    null, "India Women tour of South Africa", "series-saw-2", null,
                    "South Africa Women vs India Women", "WOMENS", "INTERNATIONAL", true, "WOMENS_INTERNATIONAL",
                    "team-saw", "team-inw", "South Africa Women", "India Women", null, null, null);
            List<RankedFeaturedCandidate> ranked = rank(withFormat, withoutFormat);
            assertThat(ranked).hasSize(1);
            assertThat(ranked.get(0).candidate().matchId()).isEqualTo("saw-1");
            assertThat(ranked.get(0).candidate().format()).isEqualTo(CricketMatchFormat.ODI);
        }

        @Test
        @DisplayName("Cross-provider records are never silently collapsed")
        void crossProviderProtected() {
            FeaturedCandidate bigBalls = sameProviderRow("bb-1",
                    "England tour of South Africa", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "South Africa", "England", "team-sa", "team-eng");
            FeaturedCandidate highlightly = new FeaturedCandidate(
                    "hl-1", "HIGHLIGHTLY", "HIGHLIGHTLY", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "England in South Africa", "series-hl", "Durban",
                    "South Africa vs England", "MENS", "INTERNATIONAL", false, null,
                    "team-sa", "team-eng", "South Africa", "England", null, null, null);
            assertThat(rank(bigBalls, highlightly)).hasSize(2);
        }

        @Test
        @DisplayName("Different competitions at the same instant are protected")
        void distinctCompetitionsProtected() {
            FeaturedCandidate generic = sameProviderRow("gen-1",
                    "ODI Cricket", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "Punjab", "Delhi", "team-pun", "team-del");
            FeaturedCandidate real = sameProviderRow("vht-1",
                    "Vijay Hazare Trophy", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "Punjab", "Delhi", "team-pun", "team-del");
            assertThat(rank(generic, real)).hasSize(2);
        }

        @Test
        @DisplayName("Different formats at the same instant are protected")
        void distinctFormatsProtected() {
            FeaturedCandidate odi = sameProviderRow("odi-1",
                    "England tour of South Africa", CricketMatchFormat.ODI,
                    Duration.ofHours(20), "South Africa", "England", "team-sa", "team-eng");
            FeaturedCandidate test = new FeaturedCandidate(
                    "test-1", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.TEST, "England tour of South Africa", "series-test", null,
                    "South Africa vs England", "MENS", "INTERNATIONAL", false, null,
                    "team-sa", "team-eng", "South Africa", "England", null, null, null);
            assertThat(rank(odi, test)).hasSize(2);
        }

        @Test
        @DisplayName("Genuine double-headers (same teams, different start times) are protected")
        void doubleHeadersProtected() {
            FeaturedCandidate morning = sameProviderRow("dh-1",
                    "Bhutan Tri-Nation T20I Series", CricketMatchFormat.T20,
                    Duration.ofHours(2), "Bahrain", "Maldives", "team-bhr", "team-mdv");
            FeaturedCandidate evening = sameProviderRow("dh-2",
                    "Bhutan Tri-Nation T20I Series", CricketMatchFormat.T20,
                    Duration.ofHours(8), "Bahrain", "Maldives", "team-bhr", "team-mdv");
            assertThat(rank(morning, evening)).hasSize(2);
        }

        @Test
        @DisplayName("Reversed home/away listings of one fixture collapse via sorted team identity")
        void reversedOrderCollapses() {
            FeaturedCandidate forward = sameProviderRow("mg-1",
                    "Mali tour of Gambia", CricketMatchFormat.T20,
                    Duration.ofHours(2), "Mali", "Gambia", "team-mli", "team-gmb");
            FeaturedCandidate reversed = new FeaturedCandidate(
                    "mg-2", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(2)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.T20, "Mali tour of Gambia", "series-mg-2", null,
                    "Gambia vs Mali", "UNKNOWN", "INTERNATIONAL", false, null,
                    "team-gmb", "team-mli", "Gambia", "Mali", null, null, null);
            List<RankedFeaturedCandidate> ranked = rank(forward, reversed);
            assertThat(ranked).hasSize(1);
            assertThat(ranked.get(0).candidate().matchId()).isEqualTo("mg-1");
        }

        @Test
        @DisplayName("Ambiguous rows (conflicting series AND category) are kept, never merged")
        void ambiguousKept() {
            FeaturedCandidate mens = new FeaturedCandidate(
                    "amb-m", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "ODI Cricket", "s-amb-m", null,
                    "X vs Y", "MENS", "INTERNATIONAL", false, null,
                    "team-x", "team-y", "X", "Y", null, null, null);
            FeaturedCandidate womens = new FeaturedCandidate(
                    "amb-w", "BIGBALLS", "BIGBALLS", CricketMatchStatus.SCHEDULED,
                    at(Duration.ofHours(20)), NOW.minusSeconds(60), NOW.minusSeconds(3600),
                    CricketMatchFormat.ODI, "Women's National Cricket League", "s-amb-w", null,
                    "X vs Y", "WOMENS", "INTERNATIONAL", false, null,
                    "team-x", "team-y", "X", "Y", null, null, null);
            assertThat(rank(mens, womens)).hasSize(2);
        }

        @Test
        @DisplayName("Suppression is deterministic regardless of input order")
        void deterministic() {
            List<RankedFeaturedCandidate> forward = rank(
                    sameProviderRow("d1", "ODI Cricket", CricketMatchFormat.ODI, Duration.ofHours(20),
                            "Railways", "Baroda", "team-rly", "team-bar"),
                    sameProviderRow("d2", "ODI Cricket", CricketMatchFormat.ODI, Duration.ofHours(20),
                            "Railways", "Baroda", "team-rly", "team-bar"));
            List<RankedFeaturedCandidate> backward = rank(
                    sameProviderRow("d2", "ODI Cricket", CricketMatchFormat.ODI, Duration.ofHours(20),
                            "Railways", "Baroda", "team-rly", "team-bar"),
                    sameProviderRow("d1", "ODI Cricket", CricketMatchFormat.ODI, Duration.ofHours(20),
                            "Railways", "Baroda", "team-rly", "team-bar"));
            assertThat(forward).hasSize(1);
            assertThat(backward).hasSize(1);
            assertThat(forward.get(0).candidate().matchId())
                    .isEqualTo(backward.get(0).candidate().matchId());
        }
    }

    // ------------------------------------------------------------------
    // Empty pools and explanation quality
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Empty and null candidate pools produce empty rankings")
    void emptyPool() {
        assertThat(FeaturedMatchRanker.rankCandidates(List.of(), NOW)).isEmpty();
        assertThat(FeaturedMatchRanker.rankCandidates(null, NOW)).isEmpty();
        assertThat(FeaturedMatchRanker.suppressDuplicates(null)).isEmpty();
        assertThat(FeaturedMatchRanker.suppressDuplicates(new ArrayList<>())).isEmpty();
    }

    @Test
    @DisplayName("Ranking explanation is human-readable and built from verified facts")
    void explanationReadable() {
        RankedFeaturedCandidate ranked = rank(indiaOdi("exp", Duration.ofHours(22))).get(0);
        assertThat(ranked.ranking().explanation())
                .contains("India senior international")
                .contains("starts in")
                .contains("verified SCHEDULED")
                .doesNotContain("null");
    }
}
