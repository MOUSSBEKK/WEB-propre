package fr.philo.supervisor.web;

import fr.philo.supervisor.table.ForkTable;
import fr.philo.supervisor.table.NaiveForkTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ForkController.class)
class ForkControllerTest {

    @TestConfiguration
    static class Config {
        @Bean
        ForkTable forkTable() {
            return new NaiveForkTable(5, 0);
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("GET, puis prise (200), seconde prise refusée (409), restitution (200)")
    void takeAndRelease() throws Exception {
        mvc.perform(get("/forks/2")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        mvc.perform(post("/forks/2/take").param("philosopher", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.granted").value(true));
        mvc.perform(post("/forks/2/take").param("philosopher", "2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.granted").value(false));
        mvc.perform(get("/forks")).andExpect(jsonPath("$.owners[2]").value(1));
        mvc.perform(post("/forks/2/release").param("philosopher", "1")).andExpect(status().isOk());
        mvc.perform(get("/forks/2")).andExpect(jsonPath("$.available").value(true));
    }

    @Test
    @DisplayName("partie 3.1 : POST /forks/acquire réserve les deux fourchettes (200), le voisin est refusé (409)")
    void acquireBoth() throws Exception {
        mvc.perform(post("/forks/acquire").contentType("application/json")
                        .content("{\"philosopher\":0,\"forks\":[0,1]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.granted").value(true));
        mvc.perform(post("/forks/acquire").contentType("application/json")
                        .content("{\"philosopher\":1,\"forks\":[1,2]}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/forks/release").contentType("application/json")
                        .content("{\"philosopher\":0,\"forks\":[0,1]}"))
                .andExpect(status().isOk());
        mvc.perform(post("/forks/acquire").contentType("application/json")
                        .content("{\"philosopher\":1,\"forks\":[1,2]}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("fourchette inexistante : 400 avec un message d'erreur")
    void unknownFork() throws Exception {
        mvc.perform(get("/forks/9")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erreur").exists());
    }

    @Test
    @DisplayName("paramètre philosopher manquant : 400")
    void missingParameter() throws Exception {
        mvc.perform(post("/forks/1/take")).andExpect(status().isBadRequest());
    }
}
