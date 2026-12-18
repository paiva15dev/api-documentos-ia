package dev.paiva.docs.queue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lê a outbox e publica no RabbitMQ.
 *
 * - FOR UPDATE SKIP LOCKED: se houver várias réplicas rodando o relay, cada uma pega
 *   linhas diferentes, sem duas publicarem a mesma mensagem nem uma esperar a outra.
 * - Publisher confirms: só marcamos como enviada depois que o RabbitMQ confirma que
 *   gravou a mensagem. Se ele cair no meio, a transação desfaz e tentamos de novo.
 * - Isso dá entrega "pelo menos uma vez": uma mensagem pode chegar duplicada (por
 *   exemplo, se o relay cair depois da confirmação e antes do commit). Por isso o
 *   worker precisa ser idempotente.
 */
@Component
@ConditionalOnProperty(name = "app.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 100;

    private record Row(long id, String payload) {
    }

    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate tx;

    OutboxRelay(JdbcTemplate jdbc, RabbitTemplate rabbit, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.tx = new TransactionTemplate(txManager);
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:500ms}")
    void publishPending() {
        try {
            Integer sent;
            // Repete enquanto encontrar lotes cheios, para esvaziar um pico rápido.
            do {
                sent = tx.execute(status -> publishBatch());
            } while (sent != null && sent == BATCH);
        } catch (RuntimeException e) {
            log.warn("Falha ao publicar a outbox, tentando de novo no próximo ciclo: {}", e.getMessage());
        }
    }

    private int publishBatch() {
        List<Row> rows = jdbc.query("""
                select id, payload::text as payload from outbox
                where sent_at is null
                order by id
                limit ?
                for update skip locked
                """, (rs, n) -> new Row(rs.getLong("id"), rs.getString("payload")), BATCH);
        if (rows.isEmpty()) {
            return 0;
        }
        rabbit.invoke(ops -> {
            for (Row row : rows) {
                ops.send(QueueNames.EXCHANGE, QueueNames.PROCESS_ROUTING_KEY, toMessage(row));
            }
            ops.waitForConfirmsOrDie(10_000);
            return null;
        });
        jdbc.batchUpdate("update outbox set sent_at = now() where id = ?",
                rows.stream().map(r -> new Object[] { r.id() }).toList());
        return rows.size();
    }

    private static Message toMessage(Row row) {
        return MessageBuilder.withBody(row.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding("UTF-8")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId("outbox-" + row.id())
                .build();
    }
}
