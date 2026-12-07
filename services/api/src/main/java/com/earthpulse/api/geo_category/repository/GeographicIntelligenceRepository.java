package com.earthpulse.api.geo_category.repository;

import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * High-performance PostGIS and relational analytical repository for Geographic & Category Intelligence.
 */
@Repository
public interface GeographicIntelligenceRepository extends JpaRepository<ProcessedArticleEntity, UUID> {

    @Query("SELECT COUNT(p) FROM ProcessedArticleEntity p")
    long countTotalProcessed();

    @Query("SELECT COUNT(DISTINCT p.publisherId) FROM ProcessedArticleEntity p")
    long countDistinctPublishers();

    @Query("SELECT COUNT(p) FROM ProcessedArticleEntity p WHERE p.geographicScope != 'UNCERTAIN' AND p.geographicScope IS NOT NULL")
    long countLocalizedArticles();

    @Query("SELECT MAX(p.normalizedPublishedAt) FROM ProcessedArticleEntity p")
    Optional<Instant> findLatestPublishedAt();

    @Query("SELECT p.primaryCategory, COUNT(p) FROM ProcessedArticleEntity p GROUP BY p.primaryCategory ORDER BY COUNT(p) DESC")
    List<Object[]> countCategoryDistribution();

    @Query(value = """
            SELECT p.country_code,
                   COALESCE(p.country, p.country_code) AS country_name,
                   COUNT(p.id) AS article_count,
                   COUNT(DISTINCT p.publisher_id) AS publisher_count,
                   MAX(p.normalized_published_at) AS latest_pub,
                   AVG(p.latitude) AS avg_lat,
                   AVG(p.longitude) AS avg_lon
            FROM processed_articles p
            WHERE p.country_code IS NOT NULL
            GROUP BY p.country_code, p.country
            ORDER BY article_count DESC
            """, nativeQuery = true)
    List<Object[]> getCountryCoverageAggregates();

    @Query(value = """
            SELECT p.state_province,
                   p.country_code,
                   COALESCE(p.country, p.country_code) AS country_name,
                   COUNT(p.id) AS article_count,
                   COUNT(DISTINCT p.publisher_id) AS publisher_count,
                   MAX(p.normalized_published_at) AS latest_pub
            FROM processed_articles p
            WHERE p.state_province IS NOT NULL
              AND (:countryCode IS NULL OR p.country_code = :countryCode)
            GROUP BY p.state_province, p.country_code, p.country
            ORDER BY article_count DESC
            """, nativeQuery = true)
    List<Object[]> getRegionCoverageAggregates(@Param("countryCode") String countryCode);

    @Query(value = """
            SELECT p.city,
                   p.state_province,
                   p.country_code,
                   COUNT(p.id) AS article_count,
                   COUNT(DISTINCT p.publisher_id) AS publisher_count,
                   MAX(p.normalized_published_at) AS latest_pub,
                   AVG(p.latitude) AS avg_lat,
                   AVG(p.longitude) AS avg_lon
            FROM processed_articles p
            WHERE p.city IS NOT NULL
              AND (:countryCode IS NULL OR p.country_code = :countryCode)
              AND (:stateProvince IS NULL OR p.state_province = :stateProvince)
            GROUP BY p.city, p.state_province, p.country_code
            ORDER BY article_count DESC
            """, nativeQuery = true)
    List<Object[]> getCityCoverageAggregates(
            @Param("countryCode") String countryCode,
            @Param("stateProvince") String stateProvince
    );

    @Query(value = """
            SELECT p.country_code, COUNT(p.id)
            FROM processed_articles p
            WHERE p.primary_category = :category
              AND p.country_code IS NOT NULL
            GROUP BY p.country_code
            ORDER BY COUNT(p.id) DESC
            """, nativeQuery = true)
    List<Object[]> getCategoryCountryDistribution(@Param("category") String category);

    @Query(value = """
            SELECT p.state_province, COUNT(p.id)
            FROM processed_articles p
            WHERE p.primary_category = :category
              AND p.state_province IS NOT NULL
            GROUP BY p.state_province
            ORDER BY COUNT(p.id) DESC
            """, nativeQuery = true)
    List<Object[]> getCategoryRegionalDistribution(@Param("category") String category);

    @Query(value = """
            SELECT COUNT(p.id)
            FROM processed_articles p
            WHERE p.matched_categories::text ILIKE '%' || :category || '%'
              AND p.primary_category != :category
            """, nativeQuery = true)
    long countSecondaryCategoryOccurrences(@Param("category") String category);

    @Query(value = """
            SELECT p.primary_category, COUNT(p.id)
            FROM processed_articles p
            WHERE (:countryCode IS NULL OR p.country_code = :countryCode)
              AND (:stateProvince IS NULL OR p.state_province = :stateProvince)
              AND (:city IS NULL OR p.city = :city)
            GROUP BY p.primary_category
            ORDER BY COUNT(p.id) DESC
            """, nativeQuery = true)
    List<Object[]> getRegionalCategoryDistribution(
            @Param("countryCode") String countryCode,
            @Param("stateProvince") String stateProvince,
            @Param("city") String city
    );

    @Query(value = """
            SELECT pub.canonical_domain
            FROM processed_articles p
            JOIN news_publishers pub ON p.publisher_id = pub.id
            WHERE (:countryCode IS NULL OR p.country_code = :countryCode)
              AND (:stateProvince IS NULL OR p.state_province = :stateProvince)
              AND (:city IS NULL OR p.city = :city)
            GROUP BY pub.canonical_domain
            ORDER BY COUNT(p.id) DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<String> getTopPublishersForRegion(
            @Param("countryCode") String countryCode,
            @Param("stateProvince") String stateProvince,
            @Param("city") String city,
            @Param("limit") int limit
    );

    @Query(value = """
            SELECT p.*
            FROM processed_articles p
            WHERE p.location IS NOT NULL
              AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :radiusMeters)
            ORDER BY ST_Distance(p.location::geography, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography) ASC,
                     p.normalized_published_at DESC NULLS LAST
            LIMIT :limit
            """, nativeQuery = true)
    List<ProcessedArticleEntity> findArticlesInRadius(
            @Param("lat") double lat,
            @Param("lon") double lon,
            @Param("radiusMeters") double radiusMeters,
            @Param("limit") int limit
    );
}
