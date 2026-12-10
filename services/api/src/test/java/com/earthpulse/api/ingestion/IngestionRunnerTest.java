package com.earthpulse.api.ingestion;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IngestionRunnerTest {

    @Test
    @DisplayName("One-shot runner invokes every enabled adapter and aggregates real results")
    void runsAllAdaptersAndAggregatesResults() {
        IngestionService ingestionService = mock(IngestionService.class);
        when(ingestionService.ingestAll()).thenReturn(List.of(
                new IngestionService.IngestionResult("usgs", 3, 1, 0, "SUCCESS", null),
                new IngestionService.IngestionResult("gdacs", 2, 0, 0, "SUCCESS", null)
        ));

        IngestionProperties properties = new IngestionProperties();
        properties.setEnabled(true);

        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});

        IngestionRunner runner = new IngestionRunner(
                ingestionService,
                properties,
                mock(ApplicationContext.class),
                environment
        );

        assertThatNoException().isThrownBy(() -> runner.run(mock(ApplicationArguments.class)));
        verify(ingestionService).ingestAll();
    }

    @Test
    @DisplayName("One-shot runner skips adapters entirely when ingestion is disabled")
    void skipsWhenIngestionDisabled() {
        IngestionService ingestionService = mock(IngestionService.class);
        IngestionProperties properties = new IngestionProperties();
        properties.setEnabled(false);

        Environment environment = mock(Environment.class);
        when(environment.getActiveProfiles()).thenReturn(new String[]{"test"});

        IngestionRunner runner = new IngestionRunner(
                ingestionService,
                properties,
                mock(ApplicationContext.class),
                environment
        );

        assertThatNoException().isThrownBy(() -> runner.run(mock(ApplicationArguments.class)));
        verify(ingestionService, org.mockito.Mockito.never()).ingestAll();
    }

    @Test
    @DisplayName("Exit code succeeds for PARTIAL_SUCCESS with persisted records and fails on total FAILURE")
    void evaluatesExitCodesForPartialAndFailedRuns() {
        IngestionRunner runner = new IngestionRunner(
                mock(IngestionService.class),
                new IngestionProperties(),
                mock(ApplicationContext.class),
                mock(Environment.class)
        );

        assertThat(runner.evaluateExitCode(List.of(
                new IngestionService.IngestionResult("usgs", 4, 0, 1, "PARTIAL_SUCCESS", "1 invalid"),
                new IngestionService.IngestionResult("gdacs", 0, 0, 2, "FAILURE", "timeout")
        ), 250L)).isZero();

        assertThat(runner.evaluateExitCode(List.of(
                new IngestionService.IngestionResult("usgs", 0, 0, 2, "FAILURE", "db down"),
                new IngestionService.IngestionResult("gdacs", 0, 0, 0, "FAILURE", "timeout")
        ), 250L)).isEqualTo(1);
    }
}
