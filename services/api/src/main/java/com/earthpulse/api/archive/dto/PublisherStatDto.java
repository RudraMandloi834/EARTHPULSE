package com.earthpulse.api.archive.dto;

import java.util.UUID;

public record PublisherStatDto(
        UUID publisherId,
        String publisherName,
        String canonicalDomain,
        String country,
        long articleCount
) {}
