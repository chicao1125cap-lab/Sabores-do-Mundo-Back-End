package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.comum.EntidadeUuid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Token de renovação rotativo: cada um vale UMA vez. Ao ser usado, nasce outro da mesma família.
 * Se um token já usado aparecer de novo (fora da janela de corrida), alguém copiou o cookie: a família
 * inteira é revogada e todos os aparelhos daquela sessão precisam entrar de novo.
 */
@Entity
@Table(name = "token_renovacao")
public class TokenRenovacao extends EntidadeUuid {

    @Column(nullable = false, updatable = false)
    private UUID usuarioId;

    @Column(nullable = false, updatable = false)
    private UUID familiaId;

    @Column(nullable = false, updatable = false, length = 64)
    private String hash;

    @Column(nullable = false, updatable = false)
    private int versaoToken;

    @Column(nullable = false, updatable = false)
    private Instant expiraEm;

    private Instant usadoEm;
    private Instant revogadoEm;

    @Column(nullable = false, updatable = false)
    private Instant criadoEm;

    protected TokenRenovacao() {
    }

    public TokenRenovacao(UUID usuarioId, UUID familiaId, String hash, int versaoToken, Duration validade) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.familiaId = familiaId;
        this.hash = hash;
        this.versaoToken = versaoToken;
        this.criadoEm = Instant.now();
        this.expiraEm = criadoEm.plus(validade);
    }

    public boolean valido(Instant agora) {
        return revogadoEm == null && usadoEm == null && agora.isBefore(expiraEm);
    }

    /** Usado há poucos segundos: dois pedidos paralelos do mesmo aparelho, não roubo. */
    public boolean usadoAgoraHaPouco(Instant agora, Duration janela) {
        return revogadoEm == null && usadoEm != null && agora.isBefore(usadoEm.plus(janela))
                && agora.isBefore(expiraEm);
    }

    public void marcarUsado(Instant agora) {
        this.usadoEm = agora;
    }

    public UUID getUsuarioId() {
        return usuarioId;
    }

    public UUID getFamiliaId() {
        return familiaId;
    }

    public int getVersaoToken() {
        return versaoToken;
    }

    public Instant getUsadoEm() {
        return usadoEm;
    }
}
