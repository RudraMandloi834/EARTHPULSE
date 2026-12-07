package com.earthpulse.api.publisher.repository;

import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PublisherRepository extends JpaRepository<PublisherEntity, UUID>, JpaSpecificationExecutor<PublisherEntity> {

    Optional<PublisherEntity> findByCanonicalDomain(String canonicalDomain);

    @Query("SELECT p FROM PublisherEntity p LEFT JOIN FETCH p.sources WHERE p.canonicalDomain = :canonicalDomain")
    Optional<PublisherEntity> findByCanonicalDomainWithSources(@Param("canonicalDomain") String canonicalDomain);

    @Query("SELECT p FROM PublisherEntity p LEFT JOIN FETCH p.sources WHERE p.id = :id")
    Optional<PublisherEntity> findByIdWithSources(@Param("id") UUID id);

    boolean existsByCanonicalDomain(String canonicalDomain);

    long countByActive(boolean active);

    long countByEligibilityStatus(PolicyEligibility eligibilityStatus);

    long countByHealthStatus(HealthStatus healthStatus);

    long countByCountryCodeIgnoreCase(String countryCode);

    long countByPublisherType(PublisherType publisherType);

    @Query("SELECT p.countryCode, COUNT(p) FROM PublisherEntity p WHERE p.countryCode IS NOT NULL GROUP BY p.countryCode")
    List<Object[]> countPublishersByCountry();
}
