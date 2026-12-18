package dev.paiva.docs.queue;

public final class QueueNames {

    private QueueNames() {
    }

    public static final String EXCHANGE = "documents";
    public static final String PROCESS_ROUTING_KEY = "process";
    public static final String PROCESS = "documents.process";

    /** Para onde vão as mensagens que falharam em todas as tentativas. */
    public static final String DEAD_LETTER_EXCHANGE = "documents.dlx";
    public static final String PROCESS_DLQ = "documents.process.dlq";
}
