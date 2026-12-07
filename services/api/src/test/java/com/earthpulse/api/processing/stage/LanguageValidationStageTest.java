package com.earthpulse.api.processing.stage;

import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.LanguageValidationDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageValidationStageTest {

    private LanguageValidationStage stage;

    @BeforeEach
    void setUp() {
        ProcessingProperties properties = new ProcessingProperties();
        properties.setMinEnglishConfidence(0.60);
        stage = new LanguageValidationStage(properties);
    }

    @Test
    @DisplayName("Should validate high-confidence English news text")
    void testValidateEnglishNews() {
        String title = "Prime Minister inaugurates new national highway corridor in Gujarat";
        String summary = "The project will improve freight transit between the industrial ports and northern states with modern safety features and smart toll systems.";

        LanguageValidationDto result = stage.validate(title, summary);

        assertThat(result.isEnglish()).isTrue();
        assertThat(result.language()).isEqualTo("en");
        assertThat(result.confidence()).isGreaterThanOrEqualTo(0.60);
    }

    @Test
    @DisplayName("Should detect non-Latin scripts such as Devanagari Hindi")
    void testDetectNonLatinScriptHindi() {
        String title = "प्रधानमंत्री ने गुजरात में नए राष्ट्रीय राजमार्ग का उद्घाटन किया";
        String summary = "यह परियोजना आधुनिक सुरक्षा सुविधाओं के साथ माल परिवहन में सुधार करेगी।";

        LanguageValidationDto result = stage.validate(title, summary);

        assertThat(result.isEnglish()).isFalse();
        assertThat(result.language()).isEqualTo("non-en");
    }

    @Test
    @DisplayName("Should detect foreign European languages like Spanish")
    void testDetectForeignEuropeanLanguage() {
        String title = "El presidente de la república anuncia medidas económicas para el país";
        String summary = "Las nuevas políticas buscan controlar la inflación y apoyar a las familias de menores ingresos con subsidios directos.";

        LanguageValidationDto result = stage.validate(title, summary);

        assertThat(result.isEnglish()).isFalse();
    }

    @Test
    @DisplayName("Should handle very short or empty headlines gracefully without throwing")
    void testHandleShortOrEmptyText() {
        LanguageValidationDto result = stage.validate("Update", "");

        assertThat(result.language()).isEqualTo("en");
        assertThat(result.confidence()).isLessThan(0.60);
        assertThat(result.isEnglish()).isFalse();
    }
}
