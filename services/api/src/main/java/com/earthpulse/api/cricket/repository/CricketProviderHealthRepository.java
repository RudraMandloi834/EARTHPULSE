package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CricketProviderHealthRepository extends JpaRepository<CricketProviderHealthEntity, String> {
}
