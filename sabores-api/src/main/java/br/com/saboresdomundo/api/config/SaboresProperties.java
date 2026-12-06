package br.com.saboresdomundo.api.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Toda a configuração própria do Sabores, validada na subida.
 * No perfil prod nenhum segredo tem valor padrão: faltou variável de ambiente, a aplicação não sobe.
 */
@Validated
@ConfigurationProperties(prefix = "sabores")
public record SaboresProperties(
        @NotNull @Valid Seguranca seguranca,
        @NotNull @Valid Cors cors,
        @NotNull @Valid App app,
        @NotNull @Valid Armazenamento armazenamento,
        @NotNull @Valid Pagamento pagamento,
        @NotNull @Valid Tarefas tarefas,
        @NotNull @Valid Limites limites) {

    /** Chaves em Base64. jwtChave, criptoChave e indiceCegoChave precisam de 32 bytes (256 bits) cada. */
    public record Seguranca(
            @NotBlank String jwtChave,
            @NotBlank String criptoChave,
            @NotBlank String indiceCegoChave,
            @DefaultValue("true") boolean cookieSeguro,
            /** Domínio do cookie XSRF-TOKEN, para o front em app.seudominio ler o token (ex.: seudominio.com.br). */
            String cookieDominio,
            @DefaultValue("15") @Min(1) @Max(60) int acessoMinutos,
            @DefaultValue("30") @Min(1) @Max(90) int renovacaoDias,
            @DefaultValue("default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'") String csp) {
    }

    /** Endereços do front que podem chamar a API. "*" é recusado na subida. */
    public record Cors(@NotEmpty List<@NotBlank String> origensPermitidas) {
    }

    /** urlFront monta os links dos e-mails. As versões dos documentos ficam gravadas em cada consentimento. */
    public record App(@NotBlank String urlFront, @NotBlank String versaoTermos, @NotBlank String versaoPrivacidade) {
    }

    /** Bucket compatível com S3: MinIO no desenvolvimento, Cloudflare R2 em produção. */
    public record Armazenamento(
            String endpoint,
            @NotBlank String regiao,
            @NotBlank String bucket,
            @NotBlank String chaveAcesso,
            @NotBlank String chaveSecreta,
            @DefaultValue("false") boolean criarBucketSeFaltar,
            @DefaultValue("10") @Min(1) int tempoLimiteSegundos) {
    }

    /** provedor: "demo" (só fora de produção) ou o provedor real quando for escolhido. */
    public record Pagamento(@NotBlank String provedor, @NotBlank String webhookSegredo) {
    }

    /** Segredo do endpoint interno de tarefas (para hospedagens que desligam o servidor sem acesso). */
    public record Tarefas(@NotBlank String segredo) {
    }

    /**
     * Freios temporários (429 + Retry-After), nunca limite de negócio: dimensionados para não barrar uso normal.
     */
    public record Limites(
            @DefaultValue("300") @Min(1) int geralPorMinutoPorIp,
            @DefaultValue("20") @Min(1) int authPorMinutoPorIp,
            @DefaultValue("5") @Min(1) int falhasDeLoginPorConta,
            @DefaultValue("120") @Min(1) int sincronizacoesPorMinutoPorConta,
            @DefaultValue("30") @Min(1) int sondagensPorDezMinutos,
            @DefaultValue("65536") @Min(1024) int corpoMaximoBytes) {
    }
}
