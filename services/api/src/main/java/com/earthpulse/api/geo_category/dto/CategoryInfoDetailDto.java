package com.earthpulse.api.geo_category.dto;

import java.util.List;

/**
 * Metadata descriptor for a canonical news category.
 */
public record CategoryInfoDetailDto(
        String categoryId,
        String displayName,
        List<String> primaryKeywords,
        List<String> secondaryKeywords,
        long articleCount
) {}
