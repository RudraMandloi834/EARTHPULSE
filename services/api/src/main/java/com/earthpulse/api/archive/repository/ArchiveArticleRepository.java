package com.earthpulse.api.archive.repository;

import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA and PostGIS spatial repository for the Historical News Archive.
 * Provides high-speed spatial indexing, bounding box, radius queries, and analytical aggregations.
 */
@Repository
public interface ArchiveArticleRepository extends JpaRepository<ProcessedArticleEntity, UUID>, JpaSpecificationExecutor<ProcessedArticleEntity> {

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.id = :id")
    Optional<ProcessedArticleEntity> findByIdWithDetails(@Param("id") UUID id);

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.syndicationClusterId = :clusterId " +
           "ORDER BY p.normalizedPublishedAt DESC")
    List<ProcessedArticleEntity> findBySyndicationClusterIdWithDetails(@Param("clusterId") String clusterId);

    @Query(value = "SELECT p.* FROM processed_articles p " +
                   "WHERE p.location IS NOT NULL " +
                   "AND p.location && ST_MakeEnvelope(:minLon, :minLat, :maxLon, :maxLat, 4326) " +
                   "ORDER BY p.normalized_published_at DESC NULLS LAST",
           countQuery = "SELECT count(*) FROM processed_articles p " +
                        "WHERE p.location IS NOT NULL " +
                        "AND p.location && ST_MakeEnvelope(:minLon, :minLat, :maxLon, :maxLat, 4326)",
           nativeQuery = true)
    Page<ProcessedArticleEntity> findWithinBoundingBox(
            @Param("minLat") double minLat,
            @Param("minLon") double minLon,
            @Param("maxLat") double maxLat,
            @Param("maxLon") double maxLon,
            Pageable pageable
    );

    @Query(value = "SELECT p.* FROM processed_articles p " +
                   "WHERE p.location IS NOT NULL " +
                   "AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:centerLon, :centerLat), 4326)::geography, :radiusMeters) " +
                   "ORDER BY ST_Distance(p.location::geography, ST_SetSRID(ST_MakePoint(:centerLon, :centerLat), 4326)::geography) ASC, " +
                   "         p.normalized_published_at DESC NULLS LAST",
           countQuery = "SELECT count(*) FROM processed_articles p " +
                        "WHERE p.location IS NOT NULL " +
                        "AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:centerLon, :centerLat), 4326)::geography, :radiusMeters)",
           nativeQuery = true)
    Page<ProcessedArticleEntity> findWithinRadius(
            @Param("centerLat") double centerLat,
            @Param("centerLon") double centerLon,
            @Param("radiusMeters") double radiusMeters,
            Pageable pageable
    );

    @Query(value = "SELECT p.* FROM processed_articles p " +
                   "WHERE p.location IS NOT NULL " +
                   "AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:centerLon, :centerLat), 4326)::geography, :radiusMeters) " +
                   "AND (p.normalized_published_at BETWEEN :fromTime AND :toTime) " +
                   "ORDER BY p.normalized_published_at DESC NULLS LAST",
           nativeQuery = true)
    List<ProcessedArticleEntity> findWithinRadiusAndWindow(
            @Param("centerLat") double centerLat,
            @Param("centerLon") double centerLon,
            @Param("radiusMeters") double radiusMeters,
            @Param("fromTime") Instant fromTime,
            @Param("toTime") Instant toTime
    );

    @Query("SELECT p.countryCode, p.country, COUNT(p) " +
           "FROM ProcessedArticleEntity p " +
           "WHERE p.countryCode IS NOT NULL " +
           "GROUP BY p.countryCode, p.country " +
           "ORDER BY COUNT(p) DESC")
    List<Object[]> countArticlesByCountryGroup(Pageable pageable);

    @Query("SELECT p.primaryCategory, COUNT(p) " +
           "FROM ProcessedArticleEntity p " +
           "GROUP BY p.primaryCategory " +
           "ORDER BY COUNT(p) DESC")
    List<Object[]> countArticlesByCategoryGroup();

    @Query(value = "SELECT pub.id, pub.name, pub.canonical_domain, pub.country, count(p.id) " +
                   "FROM processed_articles p " +
                   "JOIN news_publishers pub ON p.publisher_id = pub.id " +
                   "GROUP BY pub.id, pub.name, pub.canonical_domain, pub.country " +
                   "ORDER BY count(p.id) DESC LIMIT :limit", nativeQuery = true)
    List<Object[]> countArticlesByPublisherGroup(@Param("limit") int limit);

    @Query("SELECT COUNT(DISTINCT p.syndicationClusterId) " +
           "FROM ProcessedArticleEntity p " +
           "WHERE p.isSyndicated = true AND p.syndicationClusterId IS NOT NULL")
    long countDistinctSyndicationClusters();

    @Query("SELECT MIN(p.normalizedPublishedAt), MAX(p.normalizedPublishedAt) " +
           "FROM ProcessedArticleEntity p " +
           "WHERE p.normalizedPublishedAt IS NOT NULL")
    List<Object[]> findPublishedAtRange();

    @Query(value = "SELECT CAST(date_trunc('day', collected_at) AS date) as day, count(*) " +
                   "FROM collected_articles " +
                   "GROUP BY day ORDER BY day DESC LIMIT :limit", nativeQuery = true)
    List<Object[]> countDailyCollectionVolume(@Param("limit") int limit);

    @Query(value = "SELECT CAST(date_trunc('day', processed_at) AS date) as day, count(*) " +
                   "FROM processed_articles " +
                   "GROUP BY day ORDER BY day DESC LIMIT :limit", nativeQuery = true)
    List<Object[]> countDailyProcessingVolume(@Param("limit") int limit);
}
