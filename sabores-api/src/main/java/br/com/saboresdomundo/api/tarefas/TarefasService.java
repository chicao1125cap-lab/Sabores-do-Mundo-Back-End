package br.com.saboresdomundo.api.tarefas;

import br.com.saboresdomundo.api.auth.LinkEmailRepository;
import br.com.saboresdomundo.api.auth.TokenRenovacaoRepository;
import br.com.saboresdomundo.api.dados.SincronizacaoService;
import br.com.saboresdomundo.api.email.OutboxService;
import br.com.saboresdomundo.api.fotos.FotoService;
import br.com.saboresdomundo.api.premium.AssinaturaRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tarefas de manutenção. Todas são idempotentes e seguras com várias instâncias rodando ao mesmo tempo
 * (o envio de e-mail reserva com SKIP LOCKED; o resto são UPDATE/DELETE que dão o mesmo resultado se
 * rodarem duas vezes). Rodam pelo agendador interno e também pelo endpoint /interno/tarefas/{nome}.
 */
@Service
public class TarefasService {

    private static final Logger LOG = LoggerFactory.getLogger(TarefasService.class);

    private final Map<String, IntSupplier> tarefas = new LinkedHashMap<>();

    public TarefasService(OutboxService outbox, SincronizacaoService sincronizacao, FotoService fotos,
                          AssinaturaRepository assinaturas, TokenRenovacaoRepository tokens,
                          LinkEmailRepository links, TransactionTemplate transacao) {
        tarefas.put("emails", outbox::enviarPendentes);
        tarefas.put("assinaturas", () -> transacao.execute(s -> assinaturas.expirarVencidas(Instant.now())));
        tarefas.put("fotos", fotos::removerApagadas);
        tarefas.put("limpeza", () -> {
            Instant agora = Instant.now();
            int n = sincronizacao.purgarApagados();
            n += outbox.limparEnviados();
            // Guarda 7 dias depois de vencer: ajuda a investigar reuso de token de renovação.
            n += transacao.execute(s -> tokens.apagarVencidosAntesDe(agora.minus(Duration.ofDays(7))));
            n += transacao.execute(s -> links.apagarVencidosAntesDe(agora));
            return n;
        });
    }

    /** Roda uma tarefa pelo nome. Vazio se o nome não existe. */
    public Optional<Integer> rodar(String nome) {
        IntSupplier t = tarefas.get(nome);
        if (t == null) {
            return Optional.empty();
        }
        int n = t.getAsInt();
        if (n > 0) {
            LOG.info("Tarefa {}: {} registro(s)", nome, n);
        }
        return Optional.of(n);
    }

    /** Usado pelo agendador: uma falha (banco fora, bucket lento) não derruba o agendamento seguinte. */
    void rodarComSeguranca(String nome) {
        try {
            rodar(nome);
        } catch (RuntimeException e) {
            LOG.warn("Tarefa {} falhou: {}", nome, e.getClass().getSimpleName());
        }
    }
}
