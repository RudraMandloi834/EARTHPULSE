package com.earthpulse.api.archive.dto;

import java.util.UUID;

public record CountryStatDto(
        String countryCode,
        String country,
        long articleCount
) {}
