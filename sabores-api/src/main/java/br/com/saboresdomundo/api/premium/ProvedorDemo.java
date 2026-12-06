package br.com.saboresdomundo.api.premium;

import br.com.saboresdomundo.api.config.SaboresProperties;
import br.com.saboresdomundo.api.seguranca.Segredos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Provedor de DEMONSTRAÇÃO, sem dinheiro de verdade: "assinar" cria um teste grátis de 7 dias, como na
 * tela de planos do artifact. Só existe com sabores.pagamento.provedor=demo; no perfil prod a subida
 * recusa essa configuração (ValidacaoDeProducao).
 *
 * Os avisos (webhooks) de teste usam o mesmo esquema de assinatura que os provedores reais costumam usar:
 * cabeçalho "t=<segundos>,v1=<HMAC-SHA256 hex de t + '.' + corpo>", com janela de 5 minutos contra replay.
 */
@Component
@ConditionalOnProperty(name = "sabores.pagamento.provedor", havingValue = "demo")
class ProvedorDemo implements ProvedorPagamento {

    static final Duration TESTE = Duration.ofDays(7);
    private static final Duration JANELA = Duration.ofMinutes(5);

    private final String segredo;
    private final ObjectMapper json;

    ProvedorDemo(SaboresProperties props, ObjectMapper json) {
        this.segredo = props.pagamento().webhookSegredo();
        this.json = json;
    }

    @Override
    public String nome() {
        return "demo";
    }

    @Override
    public String cabecalhoDaAssinatura() {
        return "X-Sabores-Assinatura";
    }

    @Override
    public void cancelarNoProvedor(String idExterno) {
        // demonstração: não há cobrança para cancelar
    }

    @Override
    public Optional<String> iniciarCompra(UUID usuarioId, Plano plano, UUID assinaturaId) {
        return Optional.empty();
    }

    @Override
    public boolean avisoAutentico(String corpo, String cabecalho, Instant agora) {
        if (cabecalho == null) {
            return false;
        }
        String t = null;
        String v1 = null;
        for (String parte : cabecalho.split(",")) {
            String[] kv = parte.trim().split("=", 2);
            if (kv.length == 2 && kv[0].equals("t")) {
                t = kv[1];
            } else if (kv.length == 2 && kv[0].equals("v1")) {
                v1 = kv[1];
            }
        }
        if (t == null || v1 == null) {
            return false;
        }
        long segundos;
        try {
            segundos = Long.parseLong(t);
        } catch (NumberFormatException e) {
            return false;
        }
        Instant quando = Instant.ofEpochSecond(segundos);
        if (quando.isBefore(agora.minus(JANELA)) || quando.isAfter(agora.plus(JANELA))) {
            return false;   // aviso velho (ou do futuro): pode ser um replay
        }
        return Segredos.iguais(Segredos.hmacSha256Hex(segredo, t + "." + corpo), v1);
    }

    /** Formato de teste: {"id": "...", "tipo": "assinatura.ativada", "idExterno": "...", "validaAte": "..."} */
    @Override
    public Aviso lerAviso(String corpo) {
        try {
            JsonNode n = json.readTree(corpo);
            String tipo = n.path("tipo").asText();
            Assinatura.Situacao s = switch (tipo) {
                case "assinatura.ativada", "assinatura.renovada" -> Assinatura.Situacao.ATIVA;
                case "assinatura.cancelada" -> Assinatura.Situacao.CANCELADA;
                case "assinatura.expirada" -> Assinatura.Situacao.EXPIRADA;
                default -> null;
            };
            Instant validade = n.hasNonNull("validaAte") ? Instant.parse(n.get("validaAte").asText()) : null;
            return new Aviso(n.path("id").asText(), tipo, n.path("idExterno").asText(), s, validade);
        } catch (Exception e) {
            throw new IllegalArgumentException("Aviso ilegível", e);
        }
    }
}
