package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.comum.EntidadeUuid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Link de e-mail (confirmar conta, redefinir senha): uso único, com prazo, só o hash no banco. */
@Entity
@Table(name = "link_email")
public class LinkEmail extends EntidadeUuid {

    public enum Finalidade { CONFIRMAR_EMAIL, REDEFINIR_SENHA }

    @Column(nullable = false, updatable = false)
    private UUID usuarioId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private Finalidade finalidade;

    @Column(nullable = false, updatable = false, length = 64)
    private String hash;

    @Column(nullable = false, updatable = false)
    private Instant expiraEm;

    private Instant usadoEm;

    @Column(nullable = false, updatable = false)
    private Instant criadoEm;

    protected LinkEmail() {
    }

    public LinkEmail(UUID usuarioId, Finalidade finalidade, String hash, Duration validade) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.finalidade = finalidade;
        this.hash = hash;
        this.criadoEm = Instant.now();
        this.expiraEm = criadoEm.plus(validade);
    }

    public boolean usavel(Finalidade esperada, Instant agora) {
        return finalidade == esperada && usadoEm == null && agora.isBefore(expiraEm);
    }

    public void usar(Instant agora) {
        this.usadoEm = agora;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }
}
