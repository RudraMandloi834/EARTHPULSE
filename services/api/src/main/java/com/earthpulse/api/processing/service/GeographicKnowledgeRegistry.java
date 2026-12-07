package com.earthpulse.api.processing.service;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * High-veracity in-memory registry of sovereign nations, states/provinces,
 * and verified municipal coordinates. Zero external lookup or network dependencies.
 */
@Component
public class GeographicKnowledgeRegistry {

    public record GeoPlace(
            String name,
            String type, // COUNTRY, STATE, CITY, REGION
            String country,
            String countryCode,
            String stateProvince,
            Double latitude,
            Double longitude,
            List<String> aliases
    ) {}

    private final Map<String, GeoPlace> placesByName = new HashMap<>();
    private final Map<String, GeoPlace> countriesByCode = new HashMap<>();
    private final Set<String> ambiguousNames = Set.of(
            "washington", "georgia", "jordan", "paris", "springfield", "alexandria",
            "cambridge", "richmond", "columbia", "victoria", "hamilton", "san jose"
    );

    public GeographicKnowledgeRegistry() {
        initCountries();
        initIndianStatesAndCities();
        initWorldCities();
    }

    private void register(GeoPlace place) {
        placesByName.put(place.name().toLowerCase(Locale.ROOT), place);
        if (place.countryCode() != null && "COUNTRY".equals(place.type())) {
            countriesByCode.put(place.countryCode().toUpperCase(Locale.ROOT), place);
        }
        if (place.aliases() != null) {
            for (String alias : place.aliases()) {
                placesByName.put(alias.toLowerCase(Locale.ROOT), place);
            }
        }
    }

    public Optional<GeoPlace> lookup(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        return Optional.ofNullable(placesByName.get(name.trim().toLowerCase(Locale.ROOT)));
    }

    public Optional<GeoPlace> lookupCountryByCode(String code) {
        if (code == null || code.isBlank()) return Optional.empty();
        return Optional.ofNullable(countriesByCode.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    public boolean isAmbiguous(String name) {
        if (name == null) return false;
        return ambiguousNames.contains(name.trim().toLowerCase(Locale.ROOT));
    }

    private void initCountries() {
        register(new GeoPlace("India", "COUNTRY", "India", "IN", null, 20.5937, 78.9629, List.of("Bharat", "Indian")));
        register(new GeoPlace("United States", "COUNTRY", "United States", "US", null, 37.0902, -95.7129, List.of("USA", "U.S.", "U.S.A.", "America", "American")));
        register(new GeoPlace("United Kingdom", "COUNTRY", "United Kingdom", "GB", null, 55.3781, -3.4360, List.of("UK", "U.K.", "Britain", "British", "England")));
        register(new GeoPlace("Russia", "COUNTRY", "Russia", "RU", null, 61.5240, 105.3188, List.of("Russian", "Russian Federation")));
        register(new GeoPlace("China", "COUNTRY", "China", "CN", null, 35.8617, 104.1954, List.of("Chinese", "PRC")));
        register(new GeoPlace("Japan", "COUNTRY", "Japan", "JP", null, 36.2048, 138.2529, List.of("Japanese")));
        register(new GeoPlace("Germany", "COUNTRY", "Germany", "DE", null, 51.1657, 10.4515, List.of("German")));
        register(new GeoPlace("France", "COUNTRY", "France", "FR", null, 46.2276, 2.2137, List.of("French")));
        register(new GeoPlace("Australia", "COUNTRY", "Australia", "AU", null, -25.2744, 133.7751, List.of("Australian")));
        register(new GeoPlace("Canada", "COUNTRY", "Canada", "CA", null, 56.1304, -106.3468, List.of("Canadian")));
        register(new GeoPlace("Brazil", "COUNTRY", "Brazil", "BR", null, -14.2350, -51.9253, List.of("Brazilian")));
        register(new GeoPlace("South Africa", "COUNTRY", "South Africa", "ZA", null, -30.5595, 22.9375, List.of("South African")));
        register(new GeoPlace("Saudi Arabia", "COUNTRY", "Saudi Arabia", "SA", null, 23.8859, 45.0792, List.of("Saudi", "Riyadh")));
        register(new GeoPlace("United Arab Emirates", "COUNTRY", "United Arab Emirates", "AE", null, 23.4241, 53.8478, List.of("UAE", "Emirati", "Dubai", "Abu Dhabi")));
        register(new GeoPlace("Israel", "COUNTRY", "Israel", "IL", null, 31.0461, 34.8516, List.of("Israeli", "Jerusalem")));
        register(new GeoPlace("Ukraine", "COUNTRY", "Ukraine", "UA", null, 48.3794, 31.1656, List.of("Ukrainian", "Kyiv")));
        register(new GeoPlace("Syria", "COUNTRY", "Syria", "SY", null, 34.8021, 38.9968, List.of("Syrian", "Damascus")));
        register(new GeoPlace("Yemen", "COUNTRY", "Yemen", "YE", null, 15.5527, 48.5164, List.of("Yemeni", "Houthi", "Sanaa")));
        register(new GeoPlace("Iran", "COUNTRY", "Iran", "IR", null, 32.4279, 53.6880, List.of("Iranian", "Tehran")));
        register(new GeoPlace("Greece", "COUNTRY", "Greece", "GR", null, 39.0742, 21.8243, List.of("Greek", "Athens", "Crete")));
        register(new GeoPlace("Italy", "COUNTRY", "Italy", "IT", null, 41.8719, 12.5674, List.of("Italian", "Rome")));
        register(new GeoPlace("Spain", "COUNTRY", "Spain", "ES", null, 40.4637, -3.7492, List.of("Spanish", "Madrid")));
        register(new GeoPlace("Singapore", "COUNTRY", "Singapore", "SG", null, 1.3521, 103.8198, List.of("Singaporean")));
        register(new GeoPlace("Indonesia", "COUNTRY", "Indonesia", "ID", null, -0.7893, 113.9213, List.of("Indonesian", "Jakarta")));
        register(new GeoPlace("South Korea", "COUNTRY", "South Korea", "KR", null, 35.9078, 127.7669, List.of("Korean", "Seoul")));
        register(new GeoPlace("Mexico", "COUNTRY", "Mexico", "MX", null, 23.6345, -102.5528, List.of("Mexican")));
        register(new GeoPlace("Egypt", "COUNTRY", "Egypt", "EG", null, 26.8206, 30.8025, List.of("Egyptian", "Cairo")));
        register(new GeoPlace("Nigeria", "COUNTRY", "Nigeria", "NG", null, 9.0820, 8.6753, List.of("Nigerian", "Abuja")));
        register(new GeoPlace("Kenya", "COUNTRY", "Kenya", "KE", null, -0.0236, 37.9062, List.of("Kenyan", "Nairobi")));
    }

    private void initIndianStatesAndCities() {
        // Indian States & Centroids
        register(new GeoPlace("Odisha", "STATE", "India", "IN", "Odisha", 20.9517, 85.0985, List.of("Orissa")));
        register(new GeoPlace("Maharashtra", "STATE", "India", "IN", "Maharashtra", 19.7515, 75.7139, null));
        register(new GeoPlace("Karnataka", "STATE", "India", "IN", "Karnataka", 15.3173, 75.7139, null));
        register(new GeoPlace("Tamil Nadu", "STATE", "India", "IN", "Tamil Nadu", 11.1271, 78.6569, List.of("Tamilnadu")));
        register(new GeoPlace("Andhra Pradesh", "STATE", "India", "IN", "Andhra Pradesh", 15.9129, 79.7400, List.of("Andhra")));
        register(new GeoPlace("Telangana", "STATE", "India", "IN", "Telangana", 18.1124, 79.0193, null));
        register(new GeoPlace("Kerala", "STATE", "India", "IN", "Kerala", 10.8505, 76.2711, null));
        register(new GeoPlace("Gujarat", "STATE", "India", "IN", "Gujarat", 22.2587, 71.1924, null));
        register(new GeoPlace("Rajasthan", "STATE", "India", "IN", "Rajasthan", 27.0238, 74.2179, null));
        register(new GeoPlace("Uttar Pradesh", "STATE", "India", "IN", "Uttar Pradesh", 26.8467, 80.9462, List.of("UP")));
        register(new GeoPlace("Madhya Pradesh", "STATE", "India", "IN", "Madhya Pradesh", 22.9734, 78.6569, List.of("MP")));
        register(new GeoPlace("West Bengal", "STATE", "India", "IN", "West Bengal", 22.9868, 87.8550, List.of("Bengal")));
        register(new GeoPlace("Bihar", "STATE", "India", "IN", "Bihar", 25.0961, 85.3131, null));
        register(new GeoPlace("Punjab", "STATE", "India", "IN", "Punjab", 31.1471, 75.3412, null));
        register(new GeoPlace("Haryana", "STATE", "India", "IN", "Haryana", 29.0588, 76.0856, null));
        register(new GeoPlace("Assam", "STATE", "India", "IN", "Assam", 26.2006, 92.9376, null));
        register(new GeoPlace("Jharkhand", "STATE", "India", "IN", "Jharkhand", 23.6102, 85.2799, null));
        register(new GeoPlace("Chhattisgarh", "STATE", "India", "IN", "Chhattisgarh", 21.2787, 81.8661, null));
        register(new GeoPlace("Uttarakhand", "STATE", "India", "IN", "Uttarakhand", 30.0668, 79.0193, null));
        register(new GeoPlace("Himachal Pradesh", "STATE", "India", "IN", "Himachal Pradesh", 31.1048, 77.1734, List.of("Himachal")));
        register(new GeoPlace("Goa", "STATE", "India", "IN", "Goa", 15.2993, 74.1240, null));
        register(new GeoPlace("Jammu and Kashmir", "STATE", "India", "IN", "Jammu and Kashmir", 33.7782, 76.5762, List.of("Kashmir", "J&K")));

        // Major Indian Cities
        register(new GeoPlace("Mumbai", "CITY", "India", "IN", "Maharashtra", 18.9220, 72.8347, List.of("Bombay")));
        register(new GeoPlace("New Delhi", "CITY", "India", "IN", "Delhi", 28.6139, 77.2090, List.of("Delhi", "NCR")));
        register(new GeoPlace("Bengaluru", "CITY", "India", "IN", "Karnataka", 12.9716, 77.5946, List.of("Bangalore")));
        register(new GeoPlace("Hyderabad", "CITY", "India", "IN", "Telangana", 17.3850, 78.4867, List.of("Cyberabad")));
        register(new GeoPlace("Chennai", "CITY", "India", "IN", "Tamil Nadu", 13.0827, 80.2707, List.of("Madras")));
        register(new GeoPlace("Kolkata", "CITY", "India", "IN", "West Bengal", 22.5726, 88.3639, List.of("Calcutta")));
        register(new GeoPlace("Ahmedabad", "CITY", "India", "IN", "Gujarat", 23.0225, 72.5714, null));
        register(new GeoPlace("Pune", "CITY", "India", "IN", "Maharashtra", 18.5204, 73.8567, null));
        register(new GeoPlace("Jaipur", "CITY", "India", "IN", "Rajasthan", 26.9124, 75.7873, null));
        register(new GeoPlace("Lucknow", "CITY", "India", "IN", "Uttar Pradesh", 26.8467, 80.9462, null));
        register(new GeoPlace("Bhubaneswar", "CITY", "India", "IN", "Odisha", 20.2961, 85.8245, List.of("Bhubaneshwar")));
        register(new GeoPlace("Cuttack", "CITY", "India", "IN", "Odisha", 20.4625, 85.8830, null));
        register(new GeoPlace("Puri", "CITY", "India", "IN", "Odisha", 19.8135, 85.8312, null));
        register(new GeoPlace("Kochi", "CITY", "India", "IN", "Kerala", 9.9312, 76.2673, List.of("Cochin")));
        register(new GeoPlace("Thiruvananthapuram", "CITY", "India", "IN", "Kerala", 8.5241, 76.9366, List.of("Trivandrum")));
        register(new GeoPlace("Coimbatore", "CITY", "India", "IN", "Tamil Nadu", 11.0168, 76.9558, null));
        register(new GeoPlace("Visakhapatnam", "CITY", "India", "IN", "Andhra Pradesh", 17.6868, 83.2185, List.of("Vizag")));
        register(new GeoPlace("Vijayawada", "CITY", "India", "IN", "Andhra Pradesh", 16.5062, 80.6480, null));
        register(new GeoPlace("Indore", "CITY", "India", "IN", "Madhya Pradesh", 22.7196, 75.8577, null));
        register(new GeoPlace("Bhopal", "CITY", "India", "IN", "Madhya Pradesh", 23.2599, 77.4126, null));
        register(new GeoPlace("Patna", "CITY", "India", "IN", "Bihar", 25.5941, 85.1376, null));
        register(new GeoPlace("Chandigarh", "CITY", "India", "IN", "Chandigarh", 30.7333, 76.7794, null));
        register(new GeoPlace("Guwahati", "CITY", "India", "IN", "Assam", 26.1445, 91.7362, null));
        register(new GeoPlace("Varanasi", "CITY", "India", "IN", "Uttar Pradesh", 25.3176, 82.9739, List.of("Benares", "Kashi")));
        register(new GeoPlace("Gurugram", "CITY", "India", "IN", "Haryana", 28.4595, 77.0266, List.of("Gurgaon")));
        register(new GeoPlace("Noida", "CITY", "India", "IN", "Uttar Pradesh", 28.5355, 77.3910, null));
    }

    private void initWorldCities() {
        register(new GeoPlace("London", "CITY", "United Kingdom", "GB", "England", 51.5074, -0.1278, null));
        register(new GeoPlace("Tokyo", "CITY", "Japan", "JP", "Kanto", 35.6762, 139.6503, null));
        register(new GeoPlace("Beijing", "CITY", "China", "CN", null, 39.9042, 116.4074, List.of("Peking")));
        register(new GeoPlace("Kyiv", "CITY", "Ukraine", "UA", null, 50.4501, 30.5234, List.of("Kiev")));
        register(new GeoPlace("Moscow", "CITY", "Russia", "RU", null, 55.7558, 37.6173, null));
        register(new GeoPlace("Sydney", "CITY", "Australia", "AU", "New South Wales", -33.8688, 151.2093, null));
        register(new GeoPlace("Melbourne", "CITY", "Australia", "AU", "Victoria", -37.8136, 144.9631, null));
        register(new GeoPlace("Toronto", "CITY", "Canada", "CA", "Ontario", 43.6532, -79.3832, null));
        register(new GeoPlace("Ottawa", "CITY", "Canada", "CA", "Ontario", 45.4215, -75.6972, null));
        register(new GeoPlace("Berlin", "CITY", "Germany", "DE", null, 52.5200, 13.4050, null));
        register(new GeoPlace("Rome", "CITY", "Italy", "IT", null, 41.9028, 12.4964, null));
        register(new GeoPlace("Madrid", "CITY", "Spain", "ES", null, 40.4168, -3.7038, null));
        register(new GeoPlace("Singapore", "CITY", "Singapore", "SG", null, 1.3521, 103.8198, null));
        register(new GeoPlace("Dubai", "CITY", "United Arab Emirates", "AE", "Dubai", 25.2048, 55.2708, null));
        register(new GeoPlace("Riyadh", "CITY", "Saudi Arabia", "SA", null, 24.7136, 46.6753, null));
        register(new GeoPlace("Damascus", "CITY", "Syria", "SY", null, 33.5138, 36.2765, null));
        register(new GeoPlace("Sanaa", "CITY", "Yemen", "YE", null, 15.3694, 44.1910, List.of("Sana'a")));
        register(new GeoPlace("Tehran", "CITY", "Iran", "IR", null, 35.6892, 51.3890, null));
    }
}
