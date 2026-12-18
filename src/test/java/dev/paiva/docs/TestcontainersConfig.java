package dev.paiva.docs;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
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

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>(DockerImageName.parse("redis:8-alpine")).withExposedPorts(6379);
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
        return new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management-alpine"));
    }

    /** Storage compatível com S3 (o mesmo do Docker Compose). */
    @Bean
    GenericContainer<?> seaweedfs() {
        return new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.58"))
                .withCommand("server", "-s3", "-dir=/data")
                .withEnv("AWS_ACCESS_KEY_ID", "teste")
                .withEnv("AWS_SECRET_ACCESS_KEY", "teste-secret-123")
                .withExposedPorts(8333)
                .waitingFor(Wait.forListeningPorts(8333));
    }

    @Bean
    DynamicPropertyRegistrar storageProperties(GenericContainer<?> seaweedfs) {
        return registry -> {
            registry.add("app.storage.endpoint",
                    () -> "http://" + seaweedfs.getHost() + ":" + seaweedfs.getMappedPort(8333));
            registry.add("app.storage.access-key", () -> "teste");
            registry.add("app.storage.secret-key", () -> "teste-secret-123");
        };
    }
}
