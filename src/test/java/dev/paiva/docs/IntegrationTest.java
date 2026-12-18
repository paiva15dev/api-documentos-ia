package dev.paiva.docs;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Base dos testes de integração: app inteira + Postgres e Redis reais em containers. */
@SpringBootTest(properties = {
        // Chave só para testes (48 bytes aleatórios em Base64). Nunca use em produção.
        "app.security.jwt-secret=q8Fz3XGm0e1oP7Vb2kR9tYwL5sNcU4hJ6dA0iQxZ8vE1gM3rT7yK2nB5wC9fH4jL",
        // Testes rápidos: outbox e retries com intervalos curtos.
        "app.outbox.poll-interval=100ms",
        // Os testes verificam o limite de tentativas de login, então ele fica ligado aqui.
        "app.rate-limit.enabled=true",
        "spring.rabbitmq.listener.simple.retry.initial-interval=100ms",
        "spring.rabbitmq.listener.simple.retry.max-interval=200ms",
})
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mvc;
}
