package br.com.saboresdomundo.api.premium;

import br.com.saboresdomundo.api.comum.EntidadeUuid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Assinatura de um usuário. A situação SÓ AVANÇA (PENDENTE -> TESTE -> ATIVA -> CANCELADA/EXPIRADA):
 * um aviso atrasado do provedor nunca faz uma assinatura cancelada voltar a valer.
 * Cancelar não corta na hora: o Premium vale até valida_ate (o período já pago).
 */
@Entity
@Table(name = "assinatura")
public class Assinatura extends EntidadeUuid {

    public enum Canal { WEB, PLAY, DEMO }

    public enum Situacao {
        PENDENTE(0), TESTE(1), ATIVA(2), CANCELADA(3), EXPIRADA(3);

        final int ordem;

        Situacao(int ordem) {
            this.ordem = ordem;
        }

        public boolean emAndamento() {
            return this == PENDENTE || this == TESTE || this == ATIVA;
        }
    }

    @Column(nullable = false, updatable = false)
    private UUID usuarioId;

    @Column(nullable = false, updatable = false, length = 30)
    private String planoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private Canal canal;

    @Column(nullable = false, updatable = false, length = 30)
    private String provedor;

    @Column(nullable = false, updatable = false, length = 200)
    private String idExterno;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Situacao situacao;

    private Instant validaAte;

    /** Gravado no momento da compra; mudar o preço do plano depois não muda o que esta pessoa paga. */
    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal valorCobrado;

    @Column(nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(nullable = false)
    private Instant atualizadoEm;

    @Version
    private Integer versao;

    protected Assinatura() {
    }

    public Assinatura(UUID usuarioId, Plano plano, Canal canal, String provedor, String idExterno,
                      Situacao situacao, Instant validaAte) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.planoId = plano.getId();
        this.canal = canal;
        this.provedor = provedor;
        this.idExterno = idExterno;
        this.situacao = situacao;
        this.validaAte = validaAte;
        this.valorCobrado = plano.getPreco();
    }

    @PrePersist
    void aoCriar() {
        criadoEm = Instant.now();
        atualizadoEm = criadoEm;
    }

    @PreUpdate
    void aoAtualizar() {
        atualizadoEm = Instant.now();
    }

    /** Avança a situação; um pedido de "voltar" é ignorado (devolve false). */
    public boolean avancar(Situacao nova, Instant novaValidade) {
        if (situacao == Situacao.EXPIRADA && nova != Situacao.EXPIRADA) {
            return false;
        }
        if (nova.ordem < situacao.ordem) {
            return false;
        }
        situacao = nova;
        if (novaValidade != null && (validaAte == null || novaValidade.isAfter(validaAte))) {
            validaAte = novaValidade;
        }
        return true;
    }

    public boolean liberaPremium(Instant agora) {
        boolean pagaOuTeste = situacao == Situacao.TESTE || situacao == Situacao.ATIVA || situacao == Situacao.CANCELADA;
        return pagaOuTeste && validaAte != null && agora.isBefore(validaAte);
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public String getPlanoId() {
        return planoId;
    }

    public Canal getCanal() {
        return canal;
    }

    public Situacao getSituacao() {
        return situacao;
    }

    public Instant getValidaAte() {
        return validaAte;
    }

    public BigDecimal getValorCobrado() {
        return valorCobrado;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }
}
