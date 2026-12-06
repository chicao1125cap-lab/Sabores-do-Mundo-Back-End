package br.com.saboresdomundo.api.conta;

import br.com.saboresdomundo.api.comum.EntidadeUuid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Registro de qual versão dos Termos e da Política de Privacidade a pessoa aceitou, e quando. Nunca muda. */
@Entity
@Table(name = "consentimento")
public class Consentimento extends EntidadeUuid {

    public enum Documento { TERMOS, PRIVACIDADE }

    @Column(nullable = false, updatable = false)
    private UUID usuarioId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private Documento documento;

    @Column(nullable = false, updatable = false, length = 20)
    private String versaoDocumento;

    @Column(nullable = false, updatable = false)
    private Instant aceitoEm;

    protected Consentimento() {
    }

    public Consentimento(UUID usuarioId, Documento documento, String versaoDocumento) {
        super(UUID.randomUUID());
        this.usuarioId = usuarioId;
        this.documento = documento;
        this.versaoDocumento = versaoDocumento;
        this.aceitoEm = Instant.now();
    }

    public Documento getDocumento() {
        return documento;
    }

    public String getVersaoDocumento() {
        return versaoDocumento;
    }

    public Instant getAceitoEm() {
        return aceitoEm;
    }
}
