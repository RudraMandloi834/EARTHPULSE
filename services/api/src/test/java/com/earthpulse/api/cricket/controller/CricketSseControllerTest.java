package com.earthpulse.api.cricket.controller;

import com.earthpulse.api.cricket.event.CricketSseCapacityException;
import com.earthpulse.api.cricket.event.CricketSseService;
import com.earthpulse.api.cricket.service.CricketDataService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CricketSseControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CricketDataService dataService;

    @MockBean
    private CricketSseService sseService;

    @Test
    @DisplayName("The SSE response sets no-cache and disables proxy buffering")
    void eventsResponseHasCorrectHeaders() {
        SseEmitter emitter = new SseEmitter(0L);
        given(sseService.register(isNull())).willReturn(emitter);
        CricketController controller = new CricketController(dataService, sseService);

        ResponseEntity<SseEmitter> response = controller.events(null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(emitter);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-cache");
        assertThat(response.getHeaders().getFirst("X-Accel-Buffering")).isEqualTo("no");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONNECTION)).isEqualTo("keep-alive");
    }

    @Test
    @DisplayName("The events mapping declares text/event-stream as its produced media type")
    void eventsMappingProducesEventStream() throws Exception {
        var method = CricketController.class.getMethod("events", String.class);
        var mapping = method.getAnnotation(
                org.springframework.web.bind.annotation.GetMapping.class);

        assertThat(mapping.produces()).containsExactly(MediaType.TEXT_EVENT_STREAM_VALUE);
    }

    @Test
    @DisplayName("Last-Event-ID is forwarded to the replay buffer")
    void lastEventIdIsForwarded() {
        given(sseService.register("42")).willReturn(new SseEmitter(0L));
        CricketController controller = new CricketController(dataService, sseService);

        controller.events("42");

        verify(sseService).register("42");
    }

    @Test
    @DisplayName("Client capacity exhaustion returns a sanitized 503")
    void capacityReturnsServiceUnavailable() throws Exception {
        given(sseService.register(any())).willThrow(new CricketSseCapacityException(32));

        mockMvc.perform(get("/api/v1/cricket/events")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error", is("CRICKET_SSE_CAPACITY")))
                .andExpect(jsonPath("$.status", is(503)));
    }

    @Test
    @DisplayName("The capacity handler is sanitized and does not leak configuration")
    void capacityHandlerIsSanitized() {
        CricketController controller = new CricketController(dataService, sseService);
        var request = mock(jakarta.servlet.http.HttpServletRequest.class);
        given(request.getRequestURI()).willReturn("/api/v1/cricket/events");

        ResponseEntity<com.earthpulse.api.common.ErrorResponse> response =
                controller.handleSseCapacity(new CricketSseCapacityException(32), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody().error()).isEqualTo("CRICKET_SSE_CAPACITY");
        assertThat(response.getBody().message()).doesNotContainIgnoringCase("api key");
    }
}
