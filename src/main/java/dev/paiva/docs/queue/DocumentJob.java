package dev.paiva.docs.queue;

import java.util.UUID;

/**
 * A mensagem leva só ids, nunca o conteúdo do PDF. Mensagens pequenas deixam a fila
 * rápida, e o arquivo continua protegido no storage em vez de trafegar pelo broker.
 */
public record DocumentJob(UUID documentId, UUID ownerId) {
}
