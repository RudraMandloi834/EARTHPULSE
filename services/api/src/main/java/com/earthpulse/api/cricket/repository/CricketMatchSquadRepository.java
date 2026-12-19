package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchSquadEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CricketMatchSquadRepository
        extends JpaRepository<CricketMatchSquadEntity, CricketMatchSquadEntity.PK> {

    Optional<CricketMatchSquadEntity> findByMatchIdAndProviderAndSource(
            String matchId, String provider, String source);

    List<CricketMatchSquadEntity> findByMatchId(String matchId);
}
