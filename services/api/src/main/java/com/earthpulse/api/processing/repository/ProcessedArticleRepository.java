package com.earthpulse.api.processing.repository;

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

@Repository
public interface ProcessedArticleRepository extends JpaRepository<ProcessedArticleEntity, UUID>, JpaSpecificationExecutor<ProcessedArticleEntity> {

    boolean existsByCollectedArticleId(UUID collectedArticleId);

    Optional<ProcessedArticleEntity> findByCollectedArticleId(UUID collectedArticleId);

    List<ProcessedArticleEntity> findByCanonicalUrl(String canonicalUrl);

    @Query("SELECT p FROM ProcessedArticleEntity p WHERE p.normalizedPublishedAt >= :after ORDER BY p.normalizedPublishedAt DESC")
    List<ProcessedArticleEntity> findRecentCandidatesForSyndication(@Param("after") Instant after);

    interface SyndicationCandidateView {
        UUID getId();
        String getTitle();
        String getSyndicationClusterId();
        int getSyndicatedSourceCount();
    }

    @Query("SELECT p.id AS id, p.title AS title, p.syndicationClusterId AS syndicationClusterId, p.syndicatedSourceCount AS syndicatedSourceCount " +
           "FROM ProcessedArticleEntity p " +
           "WHERE p.isExactDuplicate = false " +
           "AND p.normalizedPublishedAt >= :after " +
           "ORDER BY p.normalizedPublishedAt DESC")
    List<SyndicationCandidateView> findRecentSyndicationCandidates(@Param("after") Instant after, Pageable pageable);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE ProcessedArticleEntity p " +
           "SET p.isSyndicated = true, " +
           "    p.syndicationClusterId = :clusterId, " +
           "    p.syndicatedSourceCount = :sourceCount, " +
           "    p.updatedAt = :now " +
           "WHERE p.id = :id")
    int updateSyndicationRoot(
            @Param("id") UUID id,
            @Param("clusterId") String clusterId,
            @Param("sourceCount") int sourceCount,
            @Param("now") Instant now
    );

    List<ProcessedArticleEntity> findByPrimaryCategoryOrderByNormalizedPublishedAtDesc(String primaryCategory, Pageable pageable);

    List<ProcessedArticleEntity> findByCountryCodeIgnoreCaseOrderByNormalizedPublishedAtDesc(String countryCode, Pageable pageable);

    List<ProcessedArticleEntity> findByCityIgnoreCaseOrderByNormalizedPublishedAtDesc(String city, Pageable pageable);

    List<ProcessedArticleEntity> findByGeographicScopeOrderByNormalizedPublishedAtDesc(String geographicScope, Pageable pageable);

    Page<ProcessedArticleEntity> findAllByOrderByNormalizedPublishedAtDesc(Pageable pageable);

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.isExactDuplicate = false " +
           "AND COALESCE(p.normalizedPublishedAt, p.createdAt) >= :after " +
           "ORDER BY COALESCE(p.normalizedPublishedAt, p.createdAt) DESC")
    List<ProcessedArticleEntity> findRecentWithPublisherAfter(@Param("after") Instant after, Pageable pageable);

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.isExactDuplicate = false " +
           "ORDER BY COALESCE(p.normalizedPublishedAt, p.createdAt) DESC")
    List<ProcessedArticleEntity> findRecentWithPublisher(Pageable pageable);

    @Query("SELECT MAX(p.normalizedPublishedAt) FROM ProcessedArticleEntity p")
    Optional<Instant> findLatestPublishedAt();

    @Query("SELECT MAX(p.processedAt) FROM ProcessedArticleEntity p")
    Optional<Instant> findLatestProcessedAt();

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.isExactDuplicate = false " +
           "AND p.publishedAtConfidence = 'EXACT' " +
           "AND p.normalizedPublishedAt IS NOT NULL " +
           "AND COALESCE(p.normalizedPublishedAt, p.createdAt) >= :after " +
           "ORDER BY p.processedAt DESC")
    List<ProcessedArticleEntity> findRecentExactTimestampsAfter(@Param("after") Instant after, Pageable pageable);

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.isExactDuplicate = false " +
           "AND COALESCE(p.normalizedPublishedAt, p.createdAt) >= :after " +
           "AND ( " +
           "  (:cityPattern IS NOT NULL AND (LOWER(COALESCE(p.city, '')) LIKE :cityPattern OR LOWER(p.title) LIKE :cityPattern)) " +
           "  OR (:aliasPattern IS NOT NULL AND (LOWER(COALESCE(p.city, '')) LIKE :aliasPattern OR LOWER(p.title) LIKE :aliasPattern)) " +
           "  OR (:regionPattern IS NOT NULL AND (LOWER(COALESCE(p.stateProvince, '')) LIKE :regionPattern OR LOWER(p.title) LIKE :regionPattern)) " +
           "  OR (:countryCode IS NOT NULL AND UPPER(COALESCE(p.countryCode, '')) = :countryCode) " +
           "  OR (:countryPattern IS NOT NULL AND (LOWER(COALESCE(p.country, '')) LIKE :countryPattern OR LOWER(p.title) LIKE :countryPattern)) " +
           ") " +
           "ORDER BY COALESCE(p.normalizedPublishedAt, p.createdAt) DESC")
    List<ProcessedArticleEntity> findLocationMatchedWithPublisherAfter(
            @Param("cityPattern") String cityPattern,
            @Param("aliasPattern") String aliasPattern,
            @Param("regionPattern") String regionPattern,
            @Param("countryCode") String countryCode,
            @Param("countryPattern") String countryPattern,
            @Param("after") Instant after,
            Pageable pageable
    );

    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.publisher " +
           "LEFT JOIN FETCH p.source " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.isExactDuplicate = false AND p.id IN :ids " +
           "ORDER BY COALESCE(p.normalizedPublishedAt, p.createdAt) DESC")
    List<ProcessedArticleEntity> findWithPublisherByIdIn(@Param("ids") List<UUID> ids);

    /** Batch image/metadata lookup for the sports spotlight (collected raw metadata only). */
    @Query("SELECT p FROM ProcessedArticleEntity p " +
           "LEFT JOIN FETCH p.collectedArticle " +
           "WHERE p.id IN :ids")
    List<ProcessedArticleEntity> findWithCollectedByIdIn(@Param("ids") List<UUID> ids);

    @Query(value = "SELECT p.id FROM processed_articles p " +
                   "WHERE p.is_exact_duplicate = false " +
                   "AND p.location IS NOT NULL " +
                   "AND COALESCE(p.normalized_published_at, p.created_at) >= :after " +
                   "AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :radiusMeters) " +
                   "ORDER BY ST_Distance(p.location::geography, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography) ASC, " +
                   "COALESCE(p.normalized_published_at, p.created_at) DESC " +
                   "LIMIT :maxRows", nativeQuery = true)
    List<UUID> findIdsWithinRadiusAfter(
            @Param("lat") double lat,
            @Param("lon") double lon,
            @Param("radiusMeters") double radiusMeters,
            @Param("after") Instant after,
            @Param("maxRows") int maxRows
    );

    long countByProcessingStatus(String processingStatus);

    long countByPrimaryCategory(String primaryCategory);

    long countByIsSyndicatedTrue();
}
