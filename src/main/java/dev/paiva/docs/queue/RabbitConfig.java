package dev.paiva.docs.queue;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RabbitConfig {

    /**
     * Topologia, criada no RabbitMQ automaticamente quando a aplicação conecta:
     *
     *   exchange "documents" --process--> fila "documents.process"
     *                                       | (rejeitada depois de todas as tentativas)
     *                                       v
     *   exchange "documents.dlx" --------> fila "documents.process.dlq"
     *
     * Tudo "durable": exchanges e filas sobrevivem a um restart do RabbitMQ, e as
     * mensagens são publicadas como persistentes (gravadas em disco).
     */
    @Bean
    Declarables topology() {
        DirectExchange exchange = new DirectExchange(QueueNames.EXCHANGE, true, false);
        DirectExchange dlx = new DirectExchange(QueueNames.DEAD_LETTER_EXCHANGE, true, false);
        Queue process = QueueBuilder.durable(QueueNames.PROCESS)
                .deadLetterExchange(QueueNames.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(QueueNames.PROCESS_ROUTING_KEY)
                // Quorum queue: replicada entre nós de um cluster RabbitMQ. Com um nó só
                // funciona igual, e o código já está pronto para alta disponibilidade.
                .quorum()
                .build();
        Queue dlq = QueueBuilder.durable(QueueNames.PROCESS_DLQ).quorum().build();
        Binding processBinding = BindingBuilder.bind(process).to(exchange).with(QueueNames.PROCESS_ROUTING_KEY);
        Binding dlqBinding = BindingBuilder.bind(dlq).to(dlx).with(QueueNames.PROCESS_ROUTING_KEY);
        return new Declarables(exchange, dlx, process, dlq, processBinding, dlqBinding);
    }

    /** Mensagens em JSON: legíveis no painel do RabbitMQ e independentes de linguagem. */
    @Bean
    MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
