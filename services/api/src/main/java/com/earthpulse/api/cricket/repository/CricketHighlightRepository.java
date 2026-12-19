package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketHighlightEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface CricketHighlightRepository extends JpaRepository<CricketHighlightEntity, String> {

    List<CricketHighlightEntity> findByMatchId(String matchId);

    List<CricketHighlightEntity> findByMatchIdOrderByPublishedAtDesc(String matchId, Pageable pageable);

    List<CricketHighlightEntity> findAllByOrderByPublishedAtDesc();

    List<CricketHighlightEntity> findAllByOrderByPublishedAtDesc(Pageable pageable);

    @Query("""
            SELECT h FROM CricketHighlightEntity h
            WHERE h.publishedAt >= :startInclusive AND h.publishedAt < :endExclusive
            ORDER BY h.publishedAt DESC
            """)
    List<CricketHighlightEntity> findByPublishedWindow(
            @Param("startInclusive") Instant startInclusive,
            @Param("endExclusive") Instant endExclusive,
            Pageable pageable);

    @Query("SELECT MAX(h.updatedAt) FROM CricketHighlightEntity h")
    Optional<Instant> findLatestUpdatedAt();

    long deleteByUpdatedAtBefore(Instant cutoff);
}
