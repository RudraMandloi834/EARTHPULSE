package com.earthpulse.api.sports.service;

import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.sports.dto.SportsNewsCard;
import com.earthpulse.api.sports.dto.SportsSpotlightItem;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic ranking and interleaving for the unified Sports Spotlight feed.
 *
 * <p>Priority order (from the product requirement, expressed as transparent
 * score bases so the ordering stays explainable):</p>
 * <ol>
 *   <li>Major breaking sports news</li>
 *   <li>Important live matches</li>
 *   <li>Important verified results</li>
 *   <li>Major upcoming fixtures</li>
 *   <li>Trending sports news (importance/freshness evidence, never a claimed
 *       popularity metric — no engagement data exists in this system)</li>
 * </ol>
 *
 * <p>Two post-passes keep the carousel varied: two cards about the same event
 * are never adjacent (event-group guard), and no card type monopolises the top
 * of the feed (type-spread guard).</p>
 */
@Service
public class SportsSpotlightRanker {

    private static final int MAX_CORROBORATION_CREDIT = 10;

    /** Everything the ranker needs; pure input, no repository access. */
    public record RankInput(
            List<SportsNewsCard> breakingNews,
            List<SportsNewsCard> trendingNews,
            List<CricketMatch> liveMatches,
            List<CricketMatch> upcomingMatches,
            List<CricketMatch> recentResults,
            boolean liveStale,
            Instant now,
            int limit
    ) {
    }

    public List<SportsSpotlightItem> rank(RankInput input) {
        Instant now = input.now() == null ? Instant.now() : input.now();
        int limit = Math.max(0, input.limit());

        List<SportsSpotlightItem> scored = new ArrayList<>();
        for (SportsNewsCard card : input.breakingNews()) {
            scored.add(breakingItem(card, now));
        }
        for (CricketMatch match : input.liveMatches()) {
            scored.add(liveItem(match, input.liveStale(), now));
        }
        for (CricketMatch match : input.recentResults()) {
            scored.add(resultItem(match, now));
        }
        for (CricketMatch match : input.upcomingMatches()) {
            scored.add(upcomingItem(match, now));
        }
        for (SportsNewsCard card : input.trendingNews()) {
            scored.add(trendingItem(card, now));
        }

        scored.sort(Comparator
                .comparingDouble(SportsSpotlightItem::score).reversed()
                .thenComparing(SportsSpotlightItem::key, Comparator.nullsLast(String::compareTo)));

        List<SportsSpotlightItem> ranked = deduplicateByEvent(scored, limit);
        ranked = separateSameEventNeighbours(ranked);
        ranked = spreadCardTypes(ranked);
        ranked = ensureNewsRepresentation(ranked, limit);
        return ranked.size() > limit ? new ArrayList<>(ranked.subList(0, limit)) : ranked;
    }

    /**
     * Keeps the feed a genuinely combined feed: when the backend has verified
     * sports news available, the rotation always carries a minimum number of
     * news cards even if the match cards score higher. The promoted cards are
     * the best-scoring news cards and they replace the lowest-ranked match
     * cards, so no card is invented and the priority order still holds.
     */
    private List<SportsSpotlightItem> ensureNewsRepresentation(List<SportsSpotlightItem> ranked, int limit) {
        if (ranked.size() <= limit || limit < 4) {
            return ranked;
        }
        int minimumNews = Math.min(3, Math.max(1, limit / 4));
        List<SportsSpotlightItem> head = new ArrayList<>(ranked.subList(0, limit));
        long newsInHead = head.stream().filter(this::isNewsItem).count();
        if (newsInHead >= minimumNews) {
            return head;
        }

        List<SportsSpotlightItem> tail = new ArrayList<>(ranked.subList(limit, ranked.size()));
        int needed = (int) (minimumNews - newsInHead);
        List<SportsSpotlightItem> promoted = new ArrayList<>();
        for (SportsSpotlightItem candidate : tail) {
            if (!isNewsItem(candidate)) {
                continue;
            }
            promoted.add(candidate);
            if (promoted.size() >= needed) {
                break;
            }
        }
        if (promoted.isEmpty()) {
            return head;
        }

        // Make room by dropping the lowest-ranked match cards of the head. News
        // cards that are already in the rotation are never dropped.
        while (head.size() + promoted.size() > limit) {
            int removeIndex = -1;
            for (int i = head.size() - 1; i >= 0; i--) {
                if (!isNewsItem(head.get(i))) {
                    removeIndex = i;
                    break;
                }
            }
            if (removeIndex < 0) {
                break;
            }
            head.remove(removeIndex);
        }

        // The promoted news cards join the rotation directly after the last
        // news card already in the head, which keeps the type spread varied.
        int insertAt = head.size();
        for (int i = head.size() - 1; i >= 0; i--) {
            if (isNewsItem(head.get(i))) {
                insertAt = i + 1;
                break;
            }
        }
        head.addAll(insertAt, promoted);
        while (head.size() > limit) {
            head.remove(head.size() - 1);
        }
        return spreadCardTypes(head);
    }

    private boolean isNewsItem(SportsSpotlightItem item) {
        return item != null && (SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(item.type())
                || SportsSpotlightItem.TYPE_TRENDING_STORY.equals(item.type()));
    }

    // ------------------------------------------------------------------
    // Per-type scoring
    // ------------------------------------------------------------------

    private SportsSpotlightItem breakingItem(SportsNewsCard card, Instant now) {
        double score = 9.0;
        List<String> reasons = new ArrayList<>();
        reasons.add("BREAKING_NEWS");
        String state = card.breakingNewsState() == null ? "" : card.breakingNewsState();
        switch (state) {
            case "MAJOR_DEVELOPING" -> {
                score += 1.0;
                reasons.add("MAJOR_DEVELOPING");
            }
            case "BREAKING" -> {
                score += 0.8;
                reasons.add("BREAKING");
            }
            case "DEVELOPING" -> {
                score += 0.4;
                reasons.add("DEVELOPING");
            }
            default -> { /* NORMAL keeps the base score */ }
        }
        score += corroborationCredit(card, reasons);
        score += impactCredit(card.eventImpactScore(), reasons);
        score += newsFreshness(card.publishedAt(), now, reasons);
        return newsItem(SportsSpotlightItem.TYPE_BREAKING_NEWS, card, score, reasons,
                buildWhyItMatters(card));
    }

    private SportsSpotlightItem trendingItem(SportsNewsCard card, Instant now) {
        double score = 4.5;
        List<String> reasons = new ArrayList<>();
        reasons.add("TRENDING_EVIDENCE");
        score += corroborationCredit(card, reasons);
        score += impactCredit(card.eventImpactScore(), reasons);
        score += newsFreshness(card.publishedAt(), now, reasons);
        if (card.publisherReliabilityScore() != null) {
            score += 0.1 * Math.max(0.0, Math.min(100.0, card.publisherReliabilityScore())) / 100.0;
            reasons.add(String.format(Locale.ROOT, "SOURCE_RELIABILITY_%.0f",
                    card.publisherReliabilityScore()));
        }
        return newsItem(SportsSpotlightItem.TYPE_TRENDING_STORY, card, score, reasons,
                buildWhyItMatters(card));
    }

    private SportsSpotlightItem liveItem(CricketMatch match, boolean stale, Instant now) {
        double score = 8.0;
        List<String> reasons = new ArrayList<>();
        reasons.add("LIVE_MATCH");
        if (stale) {
            score -= 2.0;
            reasons.add("STALE_SNAPSHOT");
        }
        return matchItem(SportsSpotlightItem.TYPE_LIVE_MATCH, match, stale, score, reasons);
    }

    private SportsSpotlightItem resultItem(CricketMatch match, Instant now) {
        double score = 6.0;
        List<String> reasons = new ArrayList<>();
        reasons.add("VERIFIED_RESULT");
        String winner = resolveWinnerLabel(match);
        if (winner != null) {
            score += 0.5;
            reasons.add("WINNER_NAMED");
        }
        score += matchRecency(match.scheduledAt() == null ? null : match.scheduledAt().toInstant(), now, reasons);
        return matchItem(SportsSpotlightItem.TYPE_MATCH_RESULT, match, false, score, reasons);
    }

    private SportsSpotlightItem upcomingItem(CricketMatch match, Instant now) {
        double score = 5.0;
        List<String> reasons = new ArrayList<>();
        reasons.add("UPCOMING_FIXTURE");
        if (match.scheduledAt() != null) {
            long hours = Math.max(0, Duration.between(now, match.scheduledAt()).toHours());
            if (hours < 6) {
                score += 0.6;
                reasons.add("STARTS_WITHIN_6H");
            } else if (hours < 12) {
                score += 0.4;
                reasons.add("STARTS_WITHIN_12H");
            } else if (hours < 24) {
                score += 0.25;
                reasons.add("STARTS_WITHIN_24H");
            } else if (hours < 72) {
                score += 0.1;
                reasons.add("STARTS_WITHIN_72H");
            }
        }
        return matchItem(SportsSpotlightItem.TYPE_UPCOMING_MATCH, match, false, score, reasons);
    }

    // ------------------------------------------------------------------
    // Item factories
    // ------------------------------------------------------------------

    private SportsSpotlightItem newsItem(String type, SportsNewsCard card, double score,
                                         List<String> reasons, String whyItMatters) {
        boolean breaking = SportsSpotlightItem.TYPE_BREAKING_NEWS.equals(type);
        return new SportsSpotlightItem(
                type,
                "news:" + card.id(),
                card.sportTopic(),
                card.sportTopicLabel(),
                eventGroupKey(card),
                round2(score),
                List.copyOf(reasons),
                null,
                card,
                false,
                null,
                null,
                null,
                null,
                whyItMatters
        );
    }

    private SportsSpotlightItem matchItem(String type, CricketMatch match, boolean stale,
                                          double score, List<String> reasons) {
        String winner = SportsSpotlightItem.TYPE_MATCH_RESULT.equals(type)
                ? resolveWinnerLabel(match) : null;
        return new SportsSpotlightItem(
                type,
                type.toLowerCase(Locale.ROOT) + ":" + match.id(),
                "CRICKET",
                "Cricket",
                "match:" + match.id(),
                round2(score),
                List.copyOf(reasons),
                match,
                null,
                stale,
                winner,
                match.series(),
                match.venue(),
                match.scheduledAt() == null ? null : match.scheduledAt().toInstant(),
                null
        );
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private double corroborationCredit(SportsNewsCard card, List<String> reasons) {
        int count = Math.min(MAX_CORROBORATION_CREDIT, Math.max(0, card.corroborationCount()));
        if (count >= 2) {
            reasons.add("CORROBORATED_BY_" + count);
            return 0.05 * count;
        }
        return 0.0;
    }

    private double impactCredit(Double impact, List<String> reasons) {
        if (impact == null || impact <= 0.0) {
            return 0.0;
        }
        reasons.add(String.format(Locale.ROOT, "EVENT_IMPACT_%.2f", impact));
        return 0.1 * Math.max(0.0, Math.min(1.0, impact));
    }

    private double newsFreshness(Instant publishedAt, Instant now, List<String> reasons) {
        if (publishedAt == null) {
            return 0.0;
        }
        long hours = Math.max(0, Duration.between(publishedAt, now).toHours());
        if (hours < 3) {
            reasons.add("PUBLISHED_UNDER_3H");
            return 0.5;
        }
        if (hours < 12) {
            reasons.add("PUBLISHED_UNDER_12H");
            return 0.35;
        }
        if (hours < 24) {
            reasons.add("PUBLISHED_UNDER_24H");
            return 0.2;
        }
        if (hours < 48) {
            reasons.add("PUBLISHED_UNDER_48H");
            return 0.1;
        }
        return 0.0;
    }

    private double matchRecency(Instant scheduledAt, Instant now, List<String> reasons) {
        if (scheduledAt == null) {
            return 0.0;
        }
        long hours = Math.max(0, Duration.between(scheduledAt, now).toHours());
        if (hours < 12) {
            reasons.add("FINISHED_UNDER_12H");
            return 0.5;
        }
        if (hours < 24) {
            reasons.add("FINISHED_UNDER_24H");
            return 0.3;
        }
        if (hours < 48) {
            reasons.add("FINISHED_UNDER_48H");
            return 0.15;
        }
        if (hours < 72) {
            reasons.add("FINISHED_UNDER_72H");
            return 0.05;
        }
        return 0.0;
    }

    /**
     * Transparent "why it matters" line built only from verified evidence.
     * No engagement or popularity metric is claimed anywhere in this system.
     */
    private String buildWhyItMatters(SportsNewsCard card) {
        List<String> parts = new ArrayList<>();
        if (card.corroborationCount() >= 3) {
            parts.add("covered by " + card.corroborationCount() + " independent publishers");
        } else if (card.corroborationCount() == 2) {
            parts.add("corroborated by 2 independent publishers");
        }
        if (card.eventImpactScore() != null && card.eventImpactScore() >= 0.5) {
            parts.add("tracked event impact "
                    + String.format(Locale.ROOT, "%.1f", card.eventImpactScore()) + "/1.0");
        }
        if (card.publisherReliabilityScore() != null && card.publisherReliabilityScore() >= 80.0) {
            parts.add("published by a high-reliability source");
        }
        if (parts.isEmpty()) {
            String source = card.sourceName() != null && !card.sourceName().isBlank()
                    ? card.sourceName()
                    : (card.publisherDomain() != null ? card.publisherDomain() : "the original publisher");
            return "Recent verified " + sportLabel(card) + " coverage from " + source + ".";
        }
        String joined = parts.size() == 1 ? parts.get(0)
                : parts.get(0) + " and " + String.join(", ", parts.subList(1, parts.size()));
        return "Important " + sportLabel(card) + " development: " + joined + ".";
    }

    private String sportLabel(SportsNewsCard card) {
        return card.sportTopicLabel() != null && !card.sportTopicLabel().isBlank()
                ? card.sportTopicLabel().toLowerCase(Locale.ROOT)
                : "sports";
    }

    /** Winner label only when the provider's own result text names that team. */
    private String resolveWinnerLabel(CricketMatch match) {
        if (match == null || match.score() == null || match.score().result() == null
                || match.score().result().isBlank() || match.teams() == null) {
            return null;
        }
        String result = match.score().result();
        for (var team : match.teams()) {
            if (team == null) continue;
            String name = team.name();
            String shortName = team.shortName();
            if (name != null && !name.isBlank()
                    && result.matches("(?i).*\\b" + java.util.regex.Pattern.quote(name) + "\\b.*")) {
                return name;
            }
            if (shortName != null && shortName.length() >= 2
                    && result.matches("(?i).*\\b" + java.util.regex.Pattern.quote(shortName) + "\\b.*")) {
                return name != null && !name.isBlank() ? name : shortName;
            }
        }
        return null;
    }

    /** Stable event identity for the adjacency guard (cluster first, then title tokens). */
    private String eventGroupKey(SportsNewsCard card) {
        if (card.clusterId() != null && !card.clusterId().isBlank()) {
            return "cluster:" + card.clusterId();
        }
        return "title:" + normalizedTitleTokens(card.title());
    }

    private String normalizedTitleTokens(String title) {
        if (title == null || title.isBlank()) {
            return "";
        }
        return title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\s]", " ")
                .trim().replaceAll("\\s+", " ");
    }

    /** Keeps the highest-scored card per event group, in score order. */
    private List<SportsSpotlightItem> deduplicateByEvent(List<SportsSpotlightItem> scored, int limit) {
        List<SportsSpotlightItem> result = new ArrayList<>();
        Set<String> seenGroups = new HashSet<>();
        for (SportsSpotlightItem item : scored) {
            if (result.size() >= Math.max(limit, 1) * 3) {
                break;
            }
            String group = item.eventGroupKey();
            if (group != null && !seenGroups.add(group)) {
                continue;
            }
            result.add(item);
        }
        return result;
    }

    /** No two adjacent cards may describe the same event. */
    private List<SportsSpotlightItem> separateSameEventNeighbours(List<SportsSpotlightItem> ranked) {
        for (int i = 0; i < ranked.size() - 1; i++) {
            String current = ranked.get(i).eventGroupKey();
            if (current == null) continue;
            if (current.equals(ranked.get(i + 1).eventGroupKey())) {
                int swap = -1;
                for (int j = i + 2; j < ranked.size(); j++) {
                    if (!current.equals(ranked.get(j).eventGroupKey())) {
                        swap = j;
                        break;
                    }
                }
                if (swap > 0) {
                    SportsSpotlightItem moved = ranked.remove(i + 1);
                    ranked.add(swap, moved);
                }
            }
        }
        return ranked;
    }

    /** No more than three consecutive cards of one type. */
    private List<SportsSpotlightItem> spreadCardTypes(List<SportsSpotlightItem> ranked) {
        for (int i = 0; i + 3 < ranked.size(); i++) {
            String type = ranked.get(i).type();
            boolean fourSame = type != null
                    && type.equals(ranked.get(i + 1).type())
                    && type.equals(ranked.get(i + 2).type())
                    && type.equals(ranked.get(i + 3).type());
            if (!fourSame) continue;
            int move = -1;
            for (int j = i + 4; j < ranked.size(); j++) {
                if (!type.equals(ranked.get(j).type())) {
                    move = j;
                    break;
                }
            }
            if (move > 0) {
                SportsSpotlightItem moved = ranked.remove(i + 3);
                ranked.add(move, moved);
            }
        }
        return ranked;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
