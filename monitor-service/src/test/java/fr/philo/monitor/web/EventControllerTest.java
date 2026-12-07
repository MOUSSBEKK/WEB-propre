package fr.philo.monitor.web;

import fr.philo.common.EventType;
import fr.philo.common.PhilosopherEvent;
import fr.philo.monitor.service.MonitorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test "tranche web" : seul le contrôleur est chargé ; le service est remplacé par un mock Mockito.
 */
@WebMvcTest(EventController.class)
class EventControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MonitorService monitor;

    @Test
    @DisplayName("POST /api/events : 202 et l'événement JSON est transmis au service")
    void receiveEvent() throws Exception {
        String json = """
                {"philosopherId":2,"type":"EATING","lamport":7,"timestamp":1000,"forks":[2,3],"strategy":"spoiled"}
                """;
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isAccepted());
        verify(monitor).record(new PhilosopherEvent(2, EventType.EATING, 7, 1000, List.of(2, 3), "spoiled"));
    }

    @Test
    @DisplayName("POST /api/events avec un JSON invalide : 400")
    void badRequest() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("{pas du json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("DELETE /api/events : 204 et remise à zéro")
    void reset() throws Exception {
        mvc.perform(delete("/api/events")).andExpect(status().isNoContent());
        verify(monitor).reset();
    }
}
