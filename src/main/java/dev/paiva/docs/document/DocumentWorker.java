package dev.paiva.docs.document;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import dev.paiva.docs.document.PdfInspector.InvalidPdfException;
import dev.paiva.docs.queue.DocumentJob;
import dev.paiva.docs.queue.QueueNames;
import dev.paiva.docs.storage.ObjectStorage;

/**
 * Consome a fila de processamento.
 *
 * Quantos documentos em paralelo: spring.rabbitmq.listener.simple.concurrency (threads
 * por instância) vezes o número de instâncias do worker. Prefetch 1 faz o RabbitMQ
 * entregar uma mensagem por vez a cada thread, então um worker ocupado não acumula
 * mensagens que outro, livre, poderia pegar.
 *
 * Erros:
 * - PDF inválido (corrompido, com senha): marca "failed" e confirma a mensagem. Tentar
 *   de novo não muda nada.
 * - Qualquer outro erro (storage fora do ar, banco lento): a exceção sobe, o Spring
 *   tenta de novo com espera crescente e, se todas falharem, a mensagem vai para a
 *   dead letter queue, onde deadLetter() marca o documento como "failed".
 */
@Component
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true", matchIfMissing = true)
class DocumentWorker {

    private static final Logger log = LoggerFactory.getLogger(DocumentWorker.class);

    private final DocumentRepository documents;
    private final OwnerScope scope;
    private final ObjectStorage storage;
    private final PdfInspector inspector;

    DocumentWorker(DocumentRepository documents, OwnerScope scope, ObjectStorage storage, PdfInspector inspector) {
        this.documents = documents;
        this.scope = scope;
        this.storage = storage;
        this.inspector = inspector;
    }

    @RabbitListener(queues = QueueNames.PROCESS)
    void process(DocumentJob job) {
        var id = job.documentId();
        var owner = job.ownerId();

        // Idempotência: só segue quem conseguir mudar o status para "processing".
        // Mensagem repetida de um documento já pronto, ou de um documento apagado,
        // é confirmada e ignorada.
        String key = scope.run(owner, () -> documents.claim(id, owner) == 1
                ? documents.findByIdAndOwnerId(id, owner).map(Document::getStorageKey).orElse(null)
                : null);
        if (key == null) {
            log.info("Documento {} já processado ou apagado; ignorando mensagem", id);
            return;
        }

        try {
            int pages = inspector.countPages(storage.get(key));
            scope.run(owner, () -> documents.markDone(id, owner, pages, Instant.now()));
            log.info("Documento {} processado: {} páginas", id, pages);
        } catch (InvalidPdfException e) {
            scope.run(owner, () -> documents.markFailed(id, owner, e.getMessage(), Instant.now()));
            log.info("Documento {} recusado: {}", id, e.getMessage());
        }
    }

    @RabbitListener(queues = QueueNames.PROCESS_DLQ)
    void deadLetter(DocumentJob job) {
        log.error("Documento {} esgotou as tentativas e foi para a dead letter queue", job.documentId());
        scope.run(job.ownerId(), () -> documents.markFailed(job.documentId(), job.ownerId(),
                "Não foi possível processar o documento agora. Tente enviar de novo mais tarde.", Instant.now()));
    }
}
