package dev.paiva.docs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class HealthTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void healthResponde() throws Exception {
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void readinessIncluiBanco() throws Exception {
        mvc.perform(get("/health/readiness")).andExpect(status().isOk());
        mvc.perform(get("/health/liveness")).andExpect(status().isOk());
    }

    @Test
    void healthNaoExpoeDetalhes() throws Exception {
        mvc.perform(get("/health")).andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void migrationsCriamPgvectorEUsuarios() {
        Integer ext = jdbc.queryForObject("select count(*) from pg_extension where extname = 'vector'", Integer.class);
        Integer tab = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'users'", Integer.class);
        assertThat(ext).isEqualTo(1);
        assertThat(tab).isEqualTo(1);
    }
}
