package com.earthpulse.api.config;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Geospatial geometry configuration for EARTHPULSE.
 * Standardizes on WGS84 Geographic Coordinate System (SRID 4326).
 *
 * IMPORTANT COORDINATE CONVENTION:
 * - Latitude: Y-axis, -90.0 to +90.0 (South to North)
 * - Longitude: X-axis, -180.0 to +180.0 (West to East)
 * - JTS / OGC Point: Coordinate(x = longitude, y = latitude)
 */
@Configuration
public class SpatialConfig {

    public static final int WGS84_SRID = 4326;

    @Bean
    public GeometryFactory geometryFactory() {
        return new GeometryFactory(new PrecisionModel(), WGS84_SRID);
    }

    /**
     * Creates a WGS84 JTS Point from longitude and latitude.
     *
     * @param longitude X-axis coordinate (-180 to 180)
     * @param latitude  Y-axis coordinate (-90 to 90)
     * @return Point with SRID 4326
     */
    public static Point createPoint(double longitude, double latitude) {
        GeometryFactory factory = new GeometryFactory(new PrecisionModel(), WGS84_SRID);
        Point point = factory.createPoint(new Coordinate(longitude, latitude));
        point.setSRID(WGS84_SRID);
        return point;
    }
}
