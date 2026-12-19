package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface CricketLiveStateRepository extends JpaRepository<CricketLiveStateEntity, CricketLiveStateEntity.PK> {

    List<CricketLiveStateEntity> findByMatchIdOrderByInningsIdAsc(String matchId);

    long deleteByUpdatedAtBefore(Instant cutoff);
}
