package br.com.saboresdomundo.api.email;

import br.com.saboresdomundo.api.seguranca.Cripto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caixa de saída de e-mail. O e-mail é GRAVADO na mesma transação do negócio (cadastro, pedido de nova
 * senha) e ENVIADO depois por uma tarefa. Se o SMTP estiver fora do ar, o cadastro não falha e nada se
 * perde: a tarefa tenta de novo. Se o cadastro falhar, o e-mail nem chega a existir.
 */
@Service
public class OutboxService {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxService.class);
    private static final int MAX_TENTATIVAS = 5;

    private final JdbcTemplate jdbc;
    private final Cripto cripto;
    private final ObjectMapper json;
    private final EnviadorDeEmail enviador;

    public OutboxService(JdbcTemplate jdbc, Cripto cripto, ObjectMapper json, EnviadorDeEmail enviador) {
        this.jdbc = jdbc;
        this.cripto = cripto;
        this.json = json;
        this.enviador = enviador;
    }

    public enum Modelo { CONFIRMAR_EMAIL, REDEFINIR_SENHA, CONTA_EXCLUIDA }

    /** Precisa estar dentro da transação de quem chama (MANDATORY): é isso que garante o "tudo ou nada". */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enfileirar(String destino, Modelo modelo, String idioma, Map<String, String> dados) {
        try {
            jdbc.update("""
                    INSERT INTO outbox_email (id, destino_cifrado, modelo, idioma, dados_cifrados, criado_em)
                    VALUES (?, ?, ?, ?, ?, ?)""",
                    UUID.randomUUID(), cripto.cifrar(destino), modelo.name(), idioma,
                    cripto.cifrar(json.writeValueAsString(dados)), Timestamp.from(Instant.now()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Envia um lote. A reserva usa UPDATE condicional com SKIP LOCKED: com várias instâncias, cada e-mail
     * é pego por uma só. Reserva vencida (instância caiu no meio) volta para a fila sozinha.
     */
    public int enviarPendentes() {
        List<Map<String, Object>> lote = jdbc.queryForList("""
                UPDATE outbox_email SET reservado_ate = now() + interval '2 minutes', tentativas = tentativas + 1
                WHERE id IN (
                    SELECT id FROM outbox_email
                    WHERE enviado_em IS NULL AND tentativas < ?
                      AND (reservado_ate IS NULL OR reservado_ate < now())
                    ORDER BY criado_em LIMIT 20
                    FOR UPDATE SKIP LOCKED)
                RETURNING id, destino_cifrado, modelo, idioma, dados_cifrados""", MAX_TENTATIVAS);
        int enviados = 0;
        for (Map<String, Object> e : lote) {
            UUID id = (UUID) e.get("id");
            try {
                @SuppressWarnings("unchecked")
                Map<String, String> dados = json.readValue(cripto.decifrar((String) e.get("dados_cifrados")), Map.class);
                enviador.enviar(cripto.decifrar((String) e.get("destino_cifrado")),
                        Modelo.valueOf((String) e.get("modelo")), (String) e.get("idioma"), dados);
                jdbc.update("UPDATE outbox_email SET enviado_em = now(), ultimo_erro = NULL WHERE id = ?", id);
                enviados++;
            } catch (Exception ex) {
                // Nunca grava o endereço nem o conteúdo no erro: só o tipo da falha.
                String erro = ex.getClass().getSimpleName();
                jdbc.update("UPDATE outbox_email SET ultimo_erro = ?, reservado_ate = NULL WHERE id = ?",
                        erro.length() > 300 ? erro.substring(0, 300) : erro, id);
                LOG.warn("Falha ao enviar e-mail {}: {}", id, erro);
            }
        }
        return enviados;
    }

    /** Apaga do banco os e-mails já enviados há mais de 30 dias (não guardamos o que não precisamos). */
    @Transactional
    public int limparEnviados() {
        return jdbc.update("DELETE FROM outbox_email WHERE enviado_em < now() - interval '30 days'");
    }
}
