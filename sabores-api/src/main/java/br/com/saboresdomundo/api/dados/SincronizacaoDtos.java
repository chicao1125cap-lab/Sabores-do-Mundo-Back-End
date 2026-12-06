package br.com.saboresdomundo.api.dados;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public final class SincronizacaoDtos {

    private SincronizacaoDtos() {
    }

    /**
     * Um item da fila do aparelho. versaoBase = a versão que o aparelho tinha quando mudou (0 = item novo).
     * O dono NÃO vem aqui: sai do token.
     */
    public record ItemEnviado(
            @NotNull TipoDeDado tipo,
            @NotBlank @Size(max = 120) String chave,
            @Min(0) int versaoBase,
            JsonNode dados,
            boolean apagado) {
    }

    /** No máximo 200 itens por lote (e o corpo inteiro cabe nos 64 KB do filtro). */
    public record Lote(@NotNull @Size(max = 200) List<@Valid @NotNull ItemEnviado> itens) {
    }

    /** aplicado | conflito (gravou, mas outro aparelho tinha mexido antes) | recusado (motivo diz por quê). */
    public record Resultado(TipoDeDado tipo, String chave, String status, Integer versao, Long seq, String motivo) {
    }

    public record RespostaLote(List<Resultado> resultados) {
    }

    public record Mudanca(TipoDeDado tipo, String chave, JsonNode dados, int versao, long seq, boolean apagado,
                          Instant atualizadoEm) {
    }

    /** cursor = o seq a guardar e mandar no próximo pedido; mais = ainda há outra página. */
    public record Mudancas(List<Mudanca> itens, long cursor, boolean mais) {
    }
}
