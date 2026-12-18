package dev.paiva.docs.common;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * RestClient com tempo limite. Sem isso, uma chamada a uma API externa que nunca
 * responde prende a thread do worker PARA SEMPRE: o documento fica "Processando" e
 * nenhuma nova tentativa acontece, porque nenhum erro foi lançado.
 */
public final class HttpClients {

    private HttpClients() {
    }

    public static RestClient.Builder withTimeouts(Duration read) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(read);
        return RestClient.builder().requestFactory(factory);
    }
}
