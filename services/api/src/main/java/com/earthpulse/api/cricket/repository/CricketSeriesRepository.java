package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface CricketSeriesRepository extends JpaRepository<CricketSeriesEntity, String> {

    List<CricketSeriesEntity> findAllByOrderBySeasonDescNameAsc();

    Page<CricketSeriesEntity> findAllByOrderBySeasonDescNameAsc(Pageable pageable);

    @Query("SELECT MAX(s.updatedAt) FROM CricketSeriesEntity s")
    Optional<Instant> findLatestUpdatedAt();
}
