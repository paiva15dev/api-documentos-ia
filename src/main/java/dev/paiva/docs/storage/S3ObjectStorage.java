package dev.paiva.docs.storage;

import java.io.InputStream;
import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Component
@EnableConfigurationProperties(S3ObjectStorage.Props.class)
class S3ObjectStorage implements ObjectStorage, AutoCloseable {

    @ConfigurationProperties("app.storage")
    record Props(String endpoint, String region, String bucket, String accessKey, String secretKey) {
    }

    private static final Logger log = LoggerFactory.getLogger(S3ObjectStorage.class);

    private final S3Client s3;
    private final String bucket;

    S3ObjectStorage(Props props) {
        this.bucket = props.bucket();
        this.s3 = S3Client.builder()
                .endpointOverride(URI.create(props.endpoint()))
                .region(Region.of(props.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(props.accessKey(), props.secretKey())))
                // Storages fora da AWS costumam usar http://host/bucket/chave.
                .forcePathStyle(true)
                .build();
        ensureBucket();
    }

    /** Conveniência de desenvolvimento. Em produção o bucket é criado pela infraestrutura. */
    private void ensureBucket() {
        try {
            s3.headBucket(b -> b.bucket(bucket));
        } catch (NoSuchBucketException e) {
            s3.createBucket(b -> b.bucket(bucket));
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                throw e;
            }
            s3.createBucket(b -> b.bucket(bucket));
        } catch (RuntimeException e) {
            // Storage fora do ar não impede a API de subir; o upload falha depois com erro claro.
            log.warn("Não foi possível verificar o bucket {}: {}", bucket, e.getMessage());
        }
    }

    @Override
    public void put(String key, InputStream content, long size, String contentType) {
        // Envia em streaming: o arquivo não é carregado inteiro na memória.
        s3.putObject(b -> b.bucket(bucket).key(key).contentType(contentType).contentLength(size),
                RequestBody.fromInputStream(content, size));
    }

    @Override
    public InputStream get(String key) {
        return s3.getObject(b -> b.bucket(bucket).key(key));
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(b -> b.bucket(bucket).key(key));
    }

    @Override
    public void close() {
        s3.close();
    }
}
