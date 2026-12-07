package com.earthpulse.api.archive.dto;

public record CategoryStatDto(
        String category,
        String displayName,
        long articleCount
) {}
