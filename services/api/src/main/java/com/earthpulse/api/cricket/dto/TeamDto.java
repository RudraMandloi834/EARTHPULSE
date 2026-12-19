package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TeamDto(
        String id,
        String name,
        @JsonAlias("shortName") @JsonProperty("short_name") String shortName,
        @JsonAlias({"logo", "image"}) @JsonProperty("logo_url") String logoUrl) {
}
