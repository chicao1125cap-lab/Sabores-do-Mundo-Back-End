package br.com.saboresdomundo.api.dados;

import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.config.SaboresProperties;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.ItemEnviado;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.Mudanca;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.Mudancas;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.Resultado;
import br.com.saboresdomundo.api.premium.PremiumService;
import br.com.saboresdomundo.api.premium.Recurso;
import br.com.saboresdomundo.api.seguranca.Cripto;
import br.com.saboresdomundo.api.seguranca.Limitador;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sincronização entre aparelhos (site e app usam a mesma conta).
 *
 * Enviar: o aparelho manda um lote da fila de mudanças. Cada item é identificado por (tipo, chave).
 * Receber: o aparelho pergunta "o que mudou depois do seq X" e recebe tudo em ordem.
 *
 * Por que a trava na linha do usuário: o seq vem de uma sequence do PostgreSQL. Sem a trava, duas
 * gravações da mesma conta poderiam pegar os seq 10 e 11 e o 11 terminar antes; um aparelho que lesse
 * nesse instante guardaria o cursor 11 e nunca veria o 10. Com a trava, dentro de uma conta, a ordem dos
 * seq é a ordem em que as gravações terminam.
 */
@Service
public class SincronizacaoService {

    private static final int PAGINA = 500;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Cripto cripto;
    private final PremiumService premium;
    private final Limitador limitador;
    private final SaboresProperties.Limites limites;

    public SincronizacaoService(JdbcTemplate jdbc, ObjectMapper json, Cripto cripto, PremiumService premium,
                                Limitador limitador, SaboresProperties props) {
        this.jdbc = jdbc;
        this.json = json;
        this.cripto = cripto;
        this.premium = premium;
        this.limitador = limitador;
        this.limites = props.limites();
    }

    @Transactional
    public List<Resultado> sincronizar(UUID usuarioId, List<ItemEnviado> itens) {
        long espera = limitador.consumir("sync:" + usuarioId, limites.sincronizacoesPorMinutoPorConta(),
                Duration.ofMinutes(1));
        if (espera > 0) {
            throw ApiException.muitasTentativas(espera);
        }
        travarUsuario(usuarioId);
        boolean assinante = premium.ehAssinante(usuarioId);
        Map<TipoDeDado, Integer> contagens = new EnumMap<>(TipoDeDado.class);
        List<Resultado> resultados = new ArrayList<>(itens.size());
        for (ItemEnviado item : itens) {
            resultados.add(aplicar(usuarioId, item, assinante, contagens));
        }
        return resultados;
    }

    private Resultado aplicar(UUID usuarioId, ItemEnviado item, boolean assinante,
                              Map<TipoDeDado, Integer> contagens) {
        TipoDeDado tipo = item.tipo();
        if (!tipo.chaveValida(item.chave())) {
            return recusado(item, "chave-invalida");
        }
        if (!item.apagado()) {
            String motivo = ValidadorDeDados.validar(tipo, item.dados());
            if (motivo != null) {
                return recusado(item, motivo);
            }
            Recurso recurso = ValidadorDeDados.recursoExigido(tipo, item.dados());
            if (recurso != null && !assinante) {
                return recusado(item, "premium-necessario");
            }
        }
        List<Map<String, Object>> atual = jdbc.queryForList("""
                SELECT versao, conteudo::text AS conteudo, conteudo_cifrado, apagado_em IS NOT NULL AS apagado
                FROM dado_usuario WHERE usuario_id = ? AND tipo = ? AND chave = ?""",
                usuarioId, tipo.name(), item.chave());
        Instant agora = Instant.now();

        if (atual.isEmpty()) {
            if (item.apagado()) {
                return new Resultado(tipo, item.chave(), "aplicado", 0, null, null);   // nada a apagar
            }
            if (!cabeMais(usuarioId, tipo, contagens)) {
                return recusado(item, "limite-de-itens");
            }
            Gravado g = jdbc.queryForObject("""
                    INSERT INTO dado_usuario (id, usuario_id, tipo, chave, conteudo, conteudo_cifrado, seq, versao,
                                              criado_em, atualizado_em)
                    VALUES (?, ?, ?, ?, ?::jsonb, ?, nextval('seq_dados_usuario'), 1, ?, ?)
                    RETURNING versao, seq""",
                    (rs, i) -> new Gravado(rs.getInt("versao"), rs.getLong("seq")),
                    UUID.randomUUID(), usuarioId, tipo.name(), item.chave(), conteudoAberto(tipo, item.dados()),
                    conteudoCifrado(tipo, item.dados()), Timestamp.from(agora), Timestamp.from(agora));
            contagens.merge(tipo, 1, Integer::sum);
            return new Resultado(tipo, item.chave(), "aplicado", g.versao(), g.seq(), null);
        }

        Map<String, Object> linha = atual.get(0);
        int versaoAtual = ((Number) linha.get("versao")).intValue();
        boolean jaApagado = Boolean.TRUE.equals(linha.get("apagado"));
        String status = item.versaoBase() == versaoAtual ? "aplicado" : "conflito";

        if (item.apagado()) {
            if (jaApagado) {
                return new Resultado(tipo, item.chave(), "aplicado", versaoAtual, null, null);
            }
            Gravado g = atualizar(usuarioId, tipo, item.chave(), "{}", null, agora, true);
            contagens.computeIfPresent(tipo, (t, n) -> n - 1);   // só ajusta se já foi contado
            return new Resultado(tipo, item.chave(), status, g.versao(), g.seq(), null);
        }

        if (!jaApagado && igual(tipo, linha, item.dados())) {
            // Reenvio do mesmo item (a rede caiu antes da resposta): nada muda, nada duplica.
            return new Resultado(tipo, item.chave(), "aplicado", versaoAtual, null, null);
        }
        if (jaApagado && !cabeMais(usuarioId, tipo, contagens)) {
            return recusado(item, "limite-de-itens");
        }
        // Vale a última gravação que chega ao servidor; "conflito" avisa o aparelho que sobrescreveu algo.
        Gravado g = atualizar(usuarioId, tipo, item.chave(), conteudoAberto(tipo, item.dados()),
                conteudoCifrado(tipo, item.dados()), agora, false);
        if (jaApagado) {
            contagens.merge(tipo, 1, Integer::sum);
        }
        return new Resultado(tipo, item.chave(), status, g.versao(), g.seq(), null);
    }

    @Transactional(readOnly = true)
    public Mudancas mudancas(UUID usuarioId, long desde) {
        if (desde < 0) {
            throw ApiException.dadosInvalidos("Cursor inválido.");
        }
        Long purgado = jdbc.queryForObject("SELECT seq_purgado FROM sinc_controle WHERE id = 1", Long.class);
        if (desde > 0 && purgado != null && desde < purgado) {
            throw new ApiException(HttpStatus.GONE, "cursor-vencido", "Cursor vencido",
                    "Faz tempo que este aparelho não sincroniza. Baixe tudo de novo (desde=0).", null, null);
        }
        List<Mudanca> itens = jdbc.query("""
                SELECT tipo, chave, conteudo::text AS conteudo, conteudo_cifrado, versao, seq,
                       apagado_em IS NOT NULL AS apagado, atualizado_em
                FROM dado_usuario WHERE usuario_id = ? AND seq > ?
                ORDER BY seq LIMIT ?""",
                (rs, i) -> {
                    boolean apagado = rs.getBoolean("apagado");
                    TipoDeDado tipo = TipoDeDado.valueOf(rs.getString("tipo"));
                    JsonNode dados = apagado ? null : ler(rs.getString("conteudo"), rs.getString("conteudo_cifrado"));
                    return new Mudanca(tipo, rs.getString("chave"), dados, rs.getInt("versao"), rs.getLong("seq"),
                            apagado, rs.getTimestamp("atualizado_em").toInstant());
                },
                usuarioId, desde, PAGINA + 1);
        boolean mais = itens.size() > PAGINA;
        if (mais) {
            itens = itens.subList(0, PAGINA);
        }
        long cursor = itens.isEmpty() ? desde : itens.get(itens.size() - 1).seq();
        return new Mudancas(itens, cursor, mais);
    }

    /** Para a exportação (LGPD): tudo o que não está apagado, agrupado por tipo. */
    @Transactional(readOnly = true)
    public Map<String, List<Map<String, Object>>> exportar(UUID usuarioId) {
        Map<String, List<Map<String, Object>>> porTipo = new LinkedHashMap<>();
        jdbc.query("""
                SELECT tipo, chave, conteudo::text AS conteudo, conteudo_cifrado, atualizado_em
                FROM dado_usuario WHERE usuario_id = ? AND apagado_em IS NULL ORDER BY tipo, seq""",
                rs -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("chave", rs.getString("chave"));
                    m.put("dados", ler(rs.getString("conteudo"), rs.getString("conteudo_cifrado")));
                    m.put("atualizadoEm", rs.getTimestamp("atualizado_em").toInstant());
                    porTipo.computeIfAbsent(rs.getString("tipo"), k -> new ArrayList<>()).add(m);
                },
                usuarioId);
        return porTipo;
    }

    /** Exclusão de conta: apaga de vez (não fica marca, a conta está sendo anonimizada). */
    @Transactional
    public void apagarTudo(UUID usuarioId) {
        jdbc.update("DELETE FROM dado_usuario WHERE usuario_id = ?", usuarioId);
    }

    /**
     * Remove de vez os itens apagados há mais de 180 dias e anota até qual seq foi removido. Um aparelho
     * com cursor anterior a isso recebe 410 e baixa tudo de novo.
     */
    @Transactional
    public int purgarApagados() {
        return jdbc.update("""
                WITH removidos AS (
                    DELETE FROM dado_usuario WHERE apagado_em < now() - interval '180 days' RETURNING seq)
                UPDATE sinc_controle
                SET seq_purgado = GREATEST(seq_purgado, COALESCE((SELECT max(seq) FROM removidos), 0))
                WHERE id = 1""");
    }

    private void travarUsuario(UUID usuarioId) {
        try {
            jdbc.queryForObject("SELECT id FROM usuario WHERE id = ? AND anonimizado_em IS NULL FOR UPDATE",
                    UUID.class, usuarioId);
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.naoEncontrado();
        }
    }

    private boolean cabeMais(UUID usuarioId, TipoDeDado tipo, Map<TipoDeDado, Integer> contagens) {
        int atuais = contagens.computeIfAbsent(tipo, t -> jdbc.queryForObject(
                "SELECT count(*) FROM dado_usuario WHERE usuario_id = ? AND tipo = ? AND apagado_em IS NULL",
                Integer.class, usuarioId, t.name()));
        return atuais < tipo.itensMax;
    }

    private Gravado atualizar(UUID usuarioId, TipoDeDado tipo, String chave, String conteudo, String cifrado,
                              Instant agora, boolean apagar) {
        return jdbc.queryForObject("""
                UPDATE dado_usuario
                SET conteudo = ?::jsonb, conteudo_cifrado = ?, versao = versao + 1,
                    seq = nextval('seq_dados_usuario'), atualizado_em = ?,
                    apagado_em = CASE WHEN ? THEN ?::timestamptz ELSE NULL END
                WHERE usuario_id = ? AND tipo = ? AND chave = ?
                RETURNING versao, seq""",
                (rs, i) -> new Gravado(rs.getInt("versao"), rs.getLong("seq")),
                conteudo, cifrado, Timestamp.from(agora), apagar, Timestamp.from(agora), usuarioId, tipo.name(), chave);
    }

    private boolean igual(TipoDeDado tipo, Map<String, Object> linha, JsonNode novo) {
        JsonNode atual = ler((String) linha.get("conteudo"), (String) linha.get("conteudo_cifrado"));
        return atual != null && atual.equals(novo);
    }

    private String conteudoAberto(TipoDeDado tipo, JsonNode dados) {
        return tipo.sensivel ? "{}" : dados.toString();
    }

    private String conteudoCifrado(TipoDeDado tipo, JsonNode dados) {
        return tipo.sensivel ? cripto.cifrar(dados.toString()) : null;
    }

    private JsonNode ler(String aberto, String cifrado) {
        try {
            return json.readTree(cifrado != null ? cripto.decifrar(cifrado) : aberto);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Conteúdo gravado ilegível", e);
        }
    }

    private static Resultado recusado(ItemEnviado item, String motivo) {
        return new Resultado(item.tipo(), item.chave(), "recusado", null, null, motivo);
    }

    private record Gravado(int versao, long seq) {
    }
}
