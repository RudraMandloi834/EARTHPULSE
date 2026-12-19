package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketTeamAliasEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CricketTeamAliasRepository extends JpaRepository<CricketTeamAliasEntity, String> {
}
