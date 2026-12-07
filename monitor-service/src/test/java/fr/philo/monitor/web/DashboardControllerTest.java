package fr.philo.monitor.web;

import fr.philo.monitor.MonitorProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * {@code @WebMvcTest} ne charge que la couche web : les {@code @ConfigurationProperties} ne sont pas
 * scannées, on les active donc explicitement.
 */
@WebMvcTest(DashboardController.class)
@EnableConfigurationProperties(MonitorProperties.class)
class DashboardControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("GET / renvoie la vue Thymeleaf 'dashboard' avec le seuil de blocage")
    void dashboard() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard"))
                .andExpect(model().attribute("longWaitMs", 5000L))
                .andExpect(content().string(containsString("Dîner des philosophes")));
    }
}
