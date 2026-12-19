package com.earthpulse.api.cricket.model;

import java.util.List;

/**
 * Provider-supplied per-team innings line score. Both lists remain nullable
 * because the provider may omit one side; no values are inferred.
 */
public record CricketLinescore(List<Integer> home, List<Integer> away) {
}
