package br.com.saboresdomundo.api.fotos;

import br.com.saboresdomundo.api.config.SaboresProperties;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

/**
 * Único módulo que fala com o bucket (S3: MinIO no desenvolvimento, Cloudflare R2 em produção).
 * Cada chamada tem tempo-limite, menor que o idle_in_transaction_session_timeout do banco: um bucket lento
 * não prende uma transação aberta para sempre.
 */
@Component
public class Armazenamento {

    private static final Logger LOG = LoggerFactory.getLogger(Armazenamento.class);

    private final S3Client s3;
    private final S3Presigner assinador;
    private final String bucket;

    public Armazenamento(SaboresProperties props) {
        SaboresProperties.Armazenamento c = props.armazenamento();
        this.bucket = c.bucket();
        StaticCredentialsProvider credenciais = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(c.chaveAcesso(), c.chaveSecreta()));
        S3Configuration caminho = S3Configuration.builder().pathStyleAccessEnabled(true).build();
        var construtor = S3Client.builder()
                .region(Region.of(c.regiao()))
                .credentialsProvider(credenciais)
                .serviceConfiguration(caminho)
                .overrideConfiguration(o -> o.apiCallTimeout(Duration.ofSeconds(c.tempoLimiteSegundos())));
        var assinadorConstrutor = S3Presigner.builder()
                .region(Region.of(c.regiao()))
                .credentialsProvider(credenciais)
                .serviceConfiguration(caminho);
        if (c.endpoint() != null && !c.endpoint().isBlank()) {
            construtor.endpointOverride(URI.create(c.endpoint()));
            assinadorConstrutor.endpointOverride(URI.create(c.endpoint()));
        }
        this.s3 = construtor.build();
        this.assinador = assinadorConstrutor.build();
        if (c.criarBucketSeFaltar()) {
            criarBucketSeFaltar();
        }
    }

    public void gravar(String chave, byte[] conteudo, String tipo) {
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(chave).contentType(tipo).build(),
                RequestBody.fromBytes(conteudo));
    }

    public void apagar(String chave) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(chave).build());
    }

    /** Link temporário (10 min) para ver uma foto privada. A foto nunca fica pública no bucket. */
    public String linkTemporario(String chave) {
        GetObjectPresignRequest pedido = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(10))
                .getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(chave).build())
                .build();
        return assinador.presignGetObject(pedido).url().toString();
    }

    /** Só no desenvolvimento (MinIO do Compose): cria o bucket se ainda não existir. */
    private void criarBucketSeFaltar() {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (NoSuchBucketException e) {
            s3.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            LOG.info("Bucket {} criado", bucket);
        } catch (RuntimeException e) {
            LOG.warn("Não consegui conferir o bucket {}: {}", bucket, e.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void fechar() {
        s3.close();
        assinador.close();
    }
}
