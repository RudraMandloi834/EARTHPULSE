package com.earthpulse.api.cricket.dto;

import java.util.List;

/** Bulk scores payload. Either {@code live} or {@code finished} is populated. */
public record BigBallsScoresResponseDto(List<BigBallsLiveScoreDto> live,
                                        List<BigBallsLiveScoreDto> finished,
                                        BigBallsScoresMetaDto meta) {
}
