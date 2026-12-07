package com.earthpulse.api.archive;

import com.earthpulse.api.archive.dto.ArchiveSearchFilter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ArchiveSearchFilterTest {

    @Test
    @DisplayName("Should resolve 24h preset to 24 hours ago")
    void testResolve24hPreset() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, "24h",
                null, null, null, null, null, null,
                null, null, null, null, null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        Instant[] range = filter.resolvePublishedAtRange();
        assertThat(range[0]).isNotNull();
        assertThat(range[1]).isNotNull();

        long diffHours = Duration.between(range[0], range[1]).toHours();
        assertThat(diffHours).isBetween(23L, 25L);
    }

    @Test
    @DisplayName("Should resolve 7d preset to 7 days ago")
    void testResolve7dPreset() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, "7d",
                null, null, null, null, null, null,
                null, null, null, null, null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        Instant[] range = filter.resolvePublishedAtRange();
        assertThat(range[0]).isNotNull();
        assertThat(range[1]).isNotNull();

        long diffDays = Duration.between(range[0], range[1]).toDays();
        assertThat(diffDays).isEqualTo(7L);
    }

    @Test
    @DisplayName("Should resolve 'all' preset with no bounds")
    void testResolveAllPreset() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, "all",
                null, null, null, null, null, null,
                null, null, null, null, null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        Instant[] range = filter.resolvePublishedAtRange();
        assertThat(range[0]).isNull();
        assertThat(range[1]).isNull();
    }

    @Test
    @DisplayName("Should correctly identify bounding box and radius queries")
    void testSpatialFlagHelpers() {
        ArchiveSearchFilter bboxFilter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                10.0, 70.0, 20.0, 80.0,
                null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        assertThat(bboxFilter.hasBoundingBox()).isTrue();
        assertThat(bboxFilter.hasRadius()).isFalse();

        ArchiveSearchFilter radiusFilter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null,
                13.0827, 80.2707, 50.0,
                0, 20, "publishedAt", "DESC"
        );

        assertThat(radiusFilter.hasBoundingBox()).isFalse();
        assertThat(radiusFilter.hasRadius()).isTrue();
    }
}
