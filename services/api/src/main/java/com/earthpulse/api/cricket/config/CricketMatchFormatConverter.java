package com.earthpulse.api.cricket.config;

import com.earthpulse.api.cricket.model.CricketMatchFormat;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/**
 * Spring MVC query-parameter converter for {@link CricketMatchFormat}.
 *
 * <p>JSON serialization emits human-readable {@code @JsonValue} labels such as
 * {@code "Test"}, {@code "First-Class"}, {@code "List A"}, {@code "Domestic T20"},
 * and {@code "The Hundred"}, which the frontend sends verbatim on filter
 * requests. Delegating to {@link CricketMatchFormat#from(String)} accepts both
 * enum constants ({@code TEST}) and display labels ({@code Test}) without
 * altering JSON contracts.</p>
 */
@Component
public class CricketMatchFormatConverter implements Converter<String, CricketMatchFormat> {

    @Override
    public CricketMatchFormat convert(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        CricketMatchFormat parsed = CricketMatchFormat.from(source);
        if (parsed == null) {
            throw new IllegalArgumentException("Unsupported cricket match format: " + source.trim());
        }
        return parsed;
    }
}
