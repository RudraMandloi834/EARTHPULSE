package com.earthpulse.api.processing.model;

/**
 * Geographic operational scope inferred for a processed article.
 */
public enum GeographicScope {
    LOCAL("Local Civic Locus"),
    REGIONAL("Regional / State Context"),
    NATIONAL("National Level"),
    GLOBAL("International / Transnational"),
    UNCERTAIN("Uncertain Locality");

    private final String description;

    GeographicScope(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
