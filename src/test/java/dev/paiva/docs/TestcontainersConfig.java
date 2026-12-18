package dev.paiva.docs;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Os testes usam um Postgres de verdade (com pgvector), igual ao de produção.
 * Assim o que passa aqui passa lá, sem surpresas de um banco em memória diferente.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfig {

    static final DockerImageName PGVECTOR = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(PGVECTOR);
    }
}
