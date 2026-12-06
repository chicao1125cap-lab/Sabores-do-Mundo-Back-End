package br.com.saboresdomundo.api.premium;

import br.com.saboresdomundo.api.comum.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Compra, cancelamento e avisos do provedor de pagamento. */
@Service
public class AssinaturaService {

    private static final Logger LOG = LoggerFactory.getLogger(AssinaturaService.class);

    private final AssinaturaRepository assinaturas;
    private final PlanoRepository planos;
    private final ObjectProvider<ProvedorPagamento> provedores;
    private final JdbcTemplate jdbc;

    public AssinaturaService(AssinaturaRepository assinaturas, PlanoRepository planos,
                             ObjectProvider<ProvedorPagamento> provedores, JdbcTemplate jdbc) {
        this.assinaturas = assinaturas;
        this.planos = planos;
        this.provedores = provedores;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> planos(String moeda) {
        List<String> recursos = Arrays.stream(Recurso.values()).map(Enum::name).toList();
        return planos.findByAtivoTrueAndMoedaOrderByPrecoAsc(moeda).stream()
                .map(p -> Map.<String, Object>of("id", p.getId(), "periodo", p.getPeriodo(), "preco", p.getPreco(),
                        "moeda", p.getMoeda(), "recursos", recursos))
                .toList();
    }

    /**
     * Começa uma assinatura. O preço vem do banco (nunca do pedido) e fica gravado na assinatura.
     * Duplo clique: o índice único de "assinatura em andamento" transforma o segundo em 409.
     */
    @Transactional
    public Map<String, Object> comprar(UUID usuarioId, String planoId) {
        ProvedorPagamento provedor = provedores.getIfAvailable();
        if (provedor == null) {
            throw ApiException.indisponivel("O pagamento ainda não está configurado.");
        }
        Plano plano = planos.findById(planoId).filter(Plano::isAtivo)
                .orElseThrow(() -> ApiException.dadosInvalidos("Plano inexistente."));
        if (assinaturas.emAndamento(usuarioId).isPresent()) {
            throw ApiException.conflito("ja-assinante", "Você já tem uma assinatura em andamento.");
        }
        boolean demo = "demo".equals(provedor.nome());
        UUID id = UUID.randomUUID();
        Assinatura a = demo
                ? new Assinatura(usuarioId, plano, Assinatura.Canal.DEMO, provedor.nome(), id.toString(),
                Assinatura.Situacao.TESTE, Instant.now().plus(ProvedorDemo.TESTE))
                : new Assinatura(usuarioId, plano, Assinatura.Canal.WEB, provedor.nome(), id.toString(),
                Assinatura.Situacao.PENDENTE, null);
        assinaturas.saveAndFlush(a);
        Optional<String> url = provedor.iniciarCompra(usuarioId, plano, a.getId());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("situacao", a.getSituacao().name());
        r.put("validaAte", a.getValidaAte());
        r.put("urlPagamento", url.orElse(null));
        return r;
    }

    @Transactional
    public void cancelar(UUID usuarioId) {
        Assinatura a = assinaturas.emAndamento(usuarioId).orElseThrow(ApiException::naoEncontrado);
        encerrar(a);
    }

    /** Na exclusão de conta: cancela o que estiver em andamento, sem erro se não houver nada. */
    @Transactional
    public void encerrarPorExclusao(UUID usuarioId) {
        assinaturas.emAndamento(usuarioId).ifPresent(this::encerrar);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> historico(UUID usuarioId) {
        return assinaturas.findByUsuarioIdOrderByCriadoEmDesc(usuarioId).stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("plano", a.getPlanoId());
            m.put("canal", a.getCanal().name());
            m.put("situacao", a.getSituacao().name());
            m.put("validaAte", a.getValidaAte());
            m.put("valorCobrado", a.getValorCobrado());
            m.put("criadoEm", a.getCriadoEm());
            return m;
        }).toList();
    }

    /**
     * Aviso do provedor (webhook). Ordem: confere a assinatura do aviso -> grava o evento com
     * UNIQUE (provedor, evento_id) -> aplica. Se o mesmo aviso chegar duas vezes, o segundo encontra o
     * evento já gravado e não faz nada. Tudo numa transação: se aplicar falhar, o evento também não fica
     * gravado e o provedor tenta de novo.
     */
    @Transactional
    public void receberAviso(String nomeProvedor, String corpo, String assinaturaDoAviso) {
        ProvedorPagamento provedor = provedores.getIfAvailable();
        if (provedor == null || !provedor.nome().equals(nomeProvedor)) {
            throw ApiException.naoEncontrado();
        }
        Instant agora = Instant.now();
        if (!provedor.avisoAutentico(corpo, assinaturaDoAviso, agora)) {
            throw ApiException.naoAutorizado("aviso-invalido", "Assinatura do aviso inválida.");
        }
        ProvedorPagamento.Aviso aviso;
        try {
            aviso = provedor.lerAviso(corpo);
        } catch (IllegalArgumentException e) {
            throw ApiException.dadosInvalidos("Aviso ilegível.");
        }
        if (aviso.eventoId() == null || aviso.eventoId().isBlank()) {
            throw ApiException.dadosInvalidos("Aviso sem id.");
        }
        List<UUID> novo = jdbc.queryForList("""
                INSERT INTO evento_pagamento (id, provedor, evento_id, tipo, carga, recebido_em)
                VALUES (?, ?, ?, ?, ?::jsonb, ?)
                ON CONFLICT (provedor, evento_id) DO NOTHING
                RETURNING id""", UUID.class, UUID.randomUUID(), nomeProvedor, aviso.eventoId(),
                trecho(aviso.tipo(), 60), corpo, Timestamp.from(agora));
        if (novo.isEmpty()) {
            return;   // aviso repetido: já aplicado antes
        }
        if (aviso.novaSituacao() != null) {
            assinaturas.buscarParaAtualizar(nomeProvedor, aviso.idExterno()).ifPresentOrElse(
                    a -> {
                        if (!a.avancar(aviso.novaSituacao(), aviso.validaAte())) {
                            LOG.info("Aviso {} ignorado: situação não volta atrás", aviso.eventoId());
                        }
                    },
                    () -> LOG.warn("Aviso {} de assinatura desconhecida", aviso.eventoId()));
        }
        jdbc.update("UPDATE evento_pagamento SET processado_em = now() WHERE id = ?", novo.get(0));
    }

    private void encerrar(Assinatura a) {
        if (a.getSituacao() == Assinatura.Situacao.PENDENTE) {
            a.avancar(Assinatura.Situacao.CANCELADA, null);
            return;
        }
        provedores.ifAvailable(p -> p.cancelarNoProvedor(a.getId().toString()));
        a.avancar(Assinatura.Situacao.CANCELADA, null);
    }

    private static String trecho(String s, int max) {
        if (s == null || s.isBlank()) {
            return "desconhecido";
        }
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Para o controller do webhook saber em qual cabeçalho procurar a assinatura. */
    public Optional<String> cabecalhoDoProvedor(String nomeProvedor) {
        ProvedorPagamento p = provedores.getIfAvailable();
        return p != null && p.nome().equals(nomeProvedor) ? Optional.of(p.cabecalhoDaAssinatura()) : Optional.empty();
    }
}
