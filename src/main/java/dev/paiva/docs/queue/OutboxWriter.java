package dev.paiva.docs.queue;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxWriter {

    private final JdbcTemplate jdbc;

    OutboxWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * MANDATORY: falha se for chamado fora de uma transação. Gravar na outbox só faz
     * sentido junto com a mudança de negócio que gerou a mensagem.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(DocumentJob job) {
        // Os dois campos são UUIDs, então montar o JSON assim é seguro.
        String payload = "{\"documentId\":\"" + job.documentId() + "\",\"ownerId\":\"" + job.ownerId() + "\"}";
        jdbc.update("insert into outbox (topic, payload) values (?, ?::jsonb)", QueueNames.PROCESS, payload);
    }
}
