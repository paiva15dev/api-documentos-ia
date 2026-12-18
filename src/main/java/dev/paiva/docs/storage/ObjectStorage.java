package dev.paiva.docs.storage;

import java.io.InputStream;

/**
 * O resto do código depende desta interface, não do SDK da AWS. Trocar S3 por R2,
 * GCS ou um storage em memória nos testes não mexe em nenhuma regra de negócio.
 */
public interface ObjectStorage {

    void put(String key, InputStream content, long size, String contentType);

    InputStream get(String key);

    void delete(String key);
}
