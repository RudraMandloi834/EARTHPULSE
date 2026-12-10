package com.earthpulse.api.events;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EventRepository extends JpaRepository<EventEntity, String>, JpaSpecificationExecutor<EventEntity> {

    Optional<EventEntity> findBySourceIdAndExternalId(String sourceId, String externalId);

    List<EventEntity> findBySourceIdAndExternalIdIn(String sourceId, Collection<String> externalIds);

    long countBySimulatedDemo(boolean simulatedDemo);

    long countByCategory(EventCategory category);

    long countBySeverity(EventSeverity severity);

    long countByCategoryAndEventTimeAfter(EventCategory category, Instant after);

    @Query("SELECT MIN(e.eventTime) FROM EventEntity e")
    Optional<Instant> findEarliestEventTime();

    @Query("SELECT MAX(e.eventTime) FROM EventEntity e")
    Optional<Instant> findLatestEventTime();

    Page<EventEntity> findByCategory(EventCategory category, Pageable pageable);

    Page<EventEntity> findByEventTimeBetween(Instant from, Instant to, Pageable pageable);

    Page<EventEntity> findByCategoryAndEventTimeBetween(
            EventCategory category,
            Instant from,
            Instant to,
            Pageable pageable
    );

    /**
     * Standard bounding box spatial query (does not cross antimeridian, west <= east).
     * Uses GiST bounding box operator (&&) and ST_Intersects against the spatial index.
     */
    @Query(value = """
            SELECT e.* FROM events e
            WHERE (e.location && ST_MakeEnvelope(:west, :south, :east, :north, 4326))
              AND ST_Intersects(e.location, ST_MakeEnvelope(:west, :south, :east, :north, 4326))
              AND (:category IS NULL OR e.category = :category)
            ORDER BY e.event_time DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<EventEntity> findEventsInStandardViewport(
            @Param("west") double west,
            @Param("south") double south,
            @Param("east") double east,
            @Param("north") double north,
            @Param("category") String category,
            @Param("limit") int limit
    );

    /**
     * Antimeridian-crossing bounding box spatial query (west > east).
     * Splits query into two envelopes: [west, 180] and [-180, east].
     */
    @Query(value = """
            SELECT e.* FROM events e
            WHERE (
                (e.location && ST_MakeEnvelope(:west, :south, 180.0, :north, 4326)
                 AND ST_Intersects(e.location, ST_MakeEnvelope(:west, :south, 180.0, :north, 4326)))
                OR
                (e.location && ST_MakeEnvelope(-180.0, :south, :east, :north, 4326)
                 AND ST_Intersects(e.location, ST_MakeEnvelope(-180.0, :south, :east, :north, 4326)))
            )
            AND (:category IS NULL OR e.category = :category)
            ORDER BY e.event_time DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<EventEntity> findEventsInAntimeridianViewport(
            @Param("west") double west,
            @Param("south") double south,
            @Param("east") double east,
            @Param("north") double north,
            @Param("category") String category,
            @Param("limit") int limit
    );
}
