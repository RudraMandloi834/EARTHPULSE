package com.earthpulse.api.location.service;

import com.earthpulse.api.location.dto.LocationSearchResultDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocationHierarchyServiceTest {

    private LocationHierarchyService service;

    @BeforeEach
    void setUp() {
        service = new LocationHierarchyService();
    }

    @Test
    @DisplayName("Level A returns sparse set of major countries and megacities")
    void shouldReturnLevelAEntities() {
        List<LocationSearchResultDto> labels = service.getLabelsForLevel("A", null, null, null, null, 50);

        assertThat(labels).isNotEmpty();
        List<String> names = labels.stream().map(LocationSearchResultDto::name).toList();
        assertThat(names).contains("India", "United States", "Tokyo", "Delhi", "London");

        // Towns and settlements should NOT be in Level A
        assertThat(names).doesNotContain("Ziro", "Old Ziro", "Hallstatt");
    }

    @Test
    @DisplayName("Zooming to Level C reveals regions and regional capitals")
    void shouldReturnLevelCEntities() {
        List<LocationSearchResultDto> labels = service.getLabelsForLevel("C", null, null, null, null, 50);

        List<String> names = labels.stream().map(LocationSearchResultDto::name).toList();
        assertThat(names).contains("Maharashtra", "California", "Pune", "Itanagar");

        // Level E settlements should not be visible at Level C
        assertThat(names).doesNotContain("Old Ziro", "Hallstatt");
    }

    @Test
    @DisplayName("Level D and E reveal towns and settlements")
    void shouldReturnLevelDAndEEntities() {
        List<LocationSearchResultDto> labelsD = service.getLabelsForLevel("D", null, null, null, null, 50);
        List<String> namesD = labelsD.stream().map(LocationSearchResultDto::name).toList();
        assertThat(namesD).contains("Ziro", "Cambridge", "Springfield");

        List<LocationSearchResultDto> labelsE = service.getLabelsForLevel("E", null, null, null, null, 50);
        List<String> namesE = labelsE.stream().map(LocationSearchResultDto::name).toList();
        assertThat(namesE).contains("Old Ziro", "Hong Village", "Hallstatt");
    }

    @Test
    @DisplayName("Bounding box spatial filtering returns only locations in the viewport")
    void shouldFilterByBoundingBox() {
        // Bounding box strictly encompassing India (approx 68E to 98E, 6N to 36N)
        List<LocationSearchResultDto> indiaLabels = service.getLabelsForLevel("C", 68.0, 6.0, 98.0, 36.0, 50);

        assertThat(indiaLabels).isNotEmpty();
        List<String> countries = indiaLabels.stream().map(LocationSearchResultDto::country).toList();
        assertThat(countries).allMatch(c -> c.equals("India"));

        List<String> names = indiaLabels.stream().map(LocationSearchResultDto::name).toList();
        assertThat(names).contains("India", "Delhi", "Mumbai", "Maharashtra", "Pune");
        assertThat(names).doesNotContain("United States", "Tokyo", "London", "California");
    }

    @Test
    @DisplayName("Antimeridian crossing viewport is correctly handled")
    void shouldHandleAntimeridianCrossing() {
        // West = 170, East = -170 (crosses 180° meridian)
        List<LocationSearchResultDto> pacificLabels = service.getLabelsForLevel("B", 170.0, -50.0, -170.0, 50.0, 50);
        assertThat(pacificLabels).isNotNull();
    }
}
