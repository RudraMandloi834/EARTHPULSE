package com.earthpulse.api.archive.dto;

import java.time.LocalDate;

public record DailyVolumeDto(
        LocalDate date,
        long volume
) {}
