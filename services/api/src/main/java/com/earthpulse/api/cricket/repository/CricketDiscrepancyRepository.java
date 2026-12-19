package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketDiscrepancyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface CricketDiscrepancyRepository extends JpaRepository<CricketDiscrepancyEntity, String> {

    List<CricketDiscrepancyEntity> findByMatchIdOrderByRecordedAtDesc(String matchId);

    long deleteByRecordedAtBefore(Instant cutoff);
}
