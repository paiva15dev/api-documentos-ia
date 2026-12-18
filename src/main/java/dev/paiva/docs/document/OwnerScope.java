package dev.paiva.docs.document;

import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executa um trecho de código numa transação "como" um usuário, para o Row Level
 * Security do Postgres saber de quem são as linhas visíveis.
 *
 * SET LOCAL e set_config(..., true) valem só até o fim da transação. Com pool de
 * conexões isso é obrigatório: um SET comum ficaria grudado na conexão, e a próxima
 * requisição que a pegasse do pool enxergaria os documentos do usuário anterior.
 */
@Component
public class OwnerScope {

    private final TransactionTemplate tx;
    private final JdbcTemplate jdbc;

    OwnerScope(PlatformTransactionManager txManager, JdbcTemplate jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    public <T> T run(UUID ownerId, Supplier<T> work) {
        return tx.execute(status -> {
            jdbc.execute("SET LOCAL ROLE documentos_app");
            jdbc.queryForObject("select set_config('app.user_id', ?, true)", String.class, ownerId.toString());
            return work.get();
        });
    }
}
