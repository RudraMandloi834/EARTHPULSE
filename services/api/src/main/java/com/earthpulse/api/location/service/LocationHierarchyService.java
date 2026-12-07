package com.earthpulse.api.location.service;

import com.earthpulse.api.location.dto.LocationSearchResultDto;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Service managing progressive hierarchical geographic records across levels A to E.
 * Sourced from Natural Earth and GeoNames public domain reference datasets.
 */
@Service
public class LocationHierarchyService {

    private final List<HierarchicalLocationRecord> records = new ArrayList<>();

    public record HierarchicalLocationRecord(
            LocationSearchResultDto dto,
            String minLevel
    ) {}

    public LocationHierarchyService() {
        initCatalog();
    }

    private void initCatalog() {
        // Level A: Countries & Megacities
        addRecord("geo-country-in", "India", 20.5937, 78.9629, "India", "IN", null, null, "country", "PCLI", 1428000000L, "A");
        addRecord("geo-country-us", "United States", 37.0902, -95.7129, "United States", "US", null, null, "country", "PCLI", 335000000L, "A");
        addRecord("geo-country-cn", "China", 35.8617, 104.1954, "China", "CN", null, null, "country", "PCLI", 1412000000L, "A");
        addRecord("geo-country-br", "Brazil", -14.2350, -51.9253, "Brazil", "BR", null, null, "country", "PCLI", 216000000L, "A");
        addRecord("geo-country-gb", "United Kingdom", 55.3781, -3.4360, "United Kingdom", "GB", null, null, "country", "PCLI", 67700000L, "A");
        addRecord("geo-country-jp", "Japan", 36.2048, 138.2529, "Japan", "JP", null, null, "country", "PCLI", 124500000L, "A");
        addRecord("geo-tokyo", "Tokyo", 35.6762, 139.6503, "Japan", "JP", "Tokyo", null, "city", "PPLC", 37400000L, "A");
        addRecord("geo-delhi", "Delhi", 28.6139, 77.2090, "India", "IN", "Delhi", null, "city", "PPLC", 32900000L, "A");
        addRecord("geo-nyc", "New York", 40.7128, -74.0060, "United States", "US", "New York", null, "city", "PPLA", 18800000L, "A");
        addRecord("geo-london", "London", 51.5074, -0.1278, "United Kingdom", "GB", "England", null, "city", "PPLC", 9500000L, "A");
        addRecord("geo-paris", "Paris", 48.8566, 2.3522, "France", "FR", "Île-de-France", null, "city", "PPLC", 11100000L, "A");

        // Level B: Continental Capitals & Metropolises
        addRecord("geo-country-de", "Germany", 51.1657, 10.4515, "Germany", "DE", null, null, "country", "PCLI", 84400000L, "B");
        addRecord("geo-country-au", "Australia", -25.2744, 133.7751, "Australia", "AU", null, null, "country", "PCLI", 26500000L, "B");
        addRecord("geo-mumbai", "Mumbai", 19.0760, 72.8777, "India", "IN", "Maharashtra", null, "city", "PPLA", 21300000L, "B");
        addRecord("geo-sao-paulo", "São Paulo", -23.5505, -46.6333, "Brazil", "BR", "São Paulo", null, "city", "PPLA", 22400000L, "B");
        addRecord("geo-cairo", "Cairo", 30.0444, 31.2357, "Egypt", "EG", "Cairo", null, "city", "PPLC", 21750000L, "B");
        addRecord("geo-berlin", "Berlin", 52.5200, 13.4050, "Germany", "DE", "Berlin", null, "city", "PPLC", 3850000L, "B");
        addRecord("geo-sydney", "Sydney", -33.8688, 151.2093, "Australia", "AU", "New South Wales", null, "city", "PPLA", 5300000L, "B");

        // Level C: Regions, States, Regional Capitals & Secondary Cities
        addRecord("geo-region-maharashtra", "Maharashtra", 19.7515, 75.7139, "India", "IN", "Maharashtra", null, "region", "ADM1", 126000000L, "C");
        addRecord("geo-region-arunachal", "Arunachal Pradesh", 28.2180, 94.7278, "India", "IN", "Arunachal Pradesh", null, "region", "ADM1", 1570000L, "C");
        addRecord("geo-region-california", "California", 36.7783, -119.4179, "United States", "US", "California", null, "region", "ADM1", 39000000L, "C");
        addRecord("geo-region-bavaria", "Bavaria", 48.7904, 11.4979, "Germany", "DE", "Bayern", null, "region", "ADM1", 13300000L, "C");
        addRecord("geo-pune", "Pune", 18.5204, 73.8567, "India", "IN", "Maharashtra", "Pune District", "city", "PPLA", 3124458L, "C");
        addRecord("geo-itanagar", "Itanagar", 27.0844, 93.6053, "India", "IN", "Arunachal Pradesh", "Papum Pare", "city", "PPLC", 59490L, "C");
        addRecord("geo-chicago", "Chicago", 41.8781, -87.6298, "United States", "US", "Illinois", "Cook County", "city", "PPLA", 8900000L, "C");
        addRecord("geo-munich", "Munich", 48.1351, 11.5820, "Germany", "DE", "Bayern", null, "city", "PPLA", 1550000L, "C");

        // Level D: Towns & District Centers
        addRecord("geo-ziro", "Ziro", 27.5950, 93.8385, "India", "IN", "Arunachal Pradesh", "Lower Subansiri", "town", "PPL", 12289L, "D");
        addRecord("geo-cambridge", "Cambridge", 52.2053, 0.1218, "United Kingdom", "GB", "England", "Cambridgeshire", "town", "PPLA2", 124000L, "D");
        addRecord("geo-springfield-il", "Springfield", 39.7817, -89.6501, "United States", "US", "Illinois", "Sangamon County", "city", "PPLA", 114394L, "D");
        addRecord("geo-springfield-mo", "Springfield", 37.2089, -93.2923, "United States", "US", "Missouri", "Greene County", "city", "PPL", 169176L, "D");

        // Level E: Local Settlements
        addRecord("geo-old-ziro", "Old Ziro", 27.6042, 93.8291, "India", "IN", "Arunachal Pradesh", "Lower Subansiri", "settlement", "PPLL", 2800L, "E");
        addRecord("geo-hong-village", "Hong Village", 27.5768, 93.8562, "India", "IN", "Arunachal Pradesh", "Lower Subansiri", "settlement", "PPLL", 3200L, "E");
        addRecord("geo-hallstatt", "Hallstatt", 47.5622, 13.6493, "Austria", "AT", "Oberösterreich", null, "settlement", "PPL", 780L, "E");
    }

    private void addRecord(String id, String name, double lat, double lon, String country,
                           String countryCode, String admin1, String admin2, String type,
                           String featureCode, Long population, String minLevel) {
        LocationSearchResultDto dto = new LocationSearchResultDto(
                id, name, lat, lon, country, countryCode, admin1, admin2, null, null,
                type, featureCode, population, null, null, "curated"
        );
        records.add(new HierarchicalLocationRecord(dto, minLevel));
    }

    public List<LocationSearchResultDto> getLabelsForLevel(String level, Double west, Double south, Double east, Double north, int limit) {
        String targetLevel = (level != null && !level.isBlank()) ? level.trim().toUpperCase(Locale.ROOT) : "A";
        int safeLimit = Math.max(1, Math.min(limit, 100));

        return records.stream()
                .filter(r -> isEligible(r.minLevel(), targetLevel))
                .filter(r -> isInViewport(r.dto().latitude(), r.dto().longitude(), west, south, east, north))
                .limit(safeLimit)
                .map(HierarchicalLocationRecord::dto)
                .toList();
    }

    private boolean isEligible(String recordLevel, String currentLevel) {
        int rOrder = levelOrder(recordLevel);
        int cOrder = levelOrder(currentLevel);
        return rOrder <= cOrder;
    }

    private int levelOrder(String lvl) {
        return switch (lvl) {
            case "A" -> 1;
            case "B" -> 2;
            case "C" -> 3;
            case "D" -> 4;
            case "E" -> 5;
            default -> 1;
        };
    }

    private boolean isInViewport(Double lat, Double lon, Double west, Double south, Double east, Double north) {
        if (west == null || south == null || east == null || north == null) {
            return true;
        }
        if (lat < south || lat > north) {
            return false;
        }
        if (west <= east) {
            return lon >= west && lon <= east;
        } else {
            // Antimeridian crossing
            return lon >= west || lon <= east;
        }
    }
}
