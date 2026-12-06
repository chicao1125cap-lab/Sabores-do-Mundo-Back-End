package br.com.saboresdomundo.api.conta;

import br.com.saboresdomundo.api.comum.EntidadeUuid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Conta. Nome e e-mail ficam cifrados; o login acha a conta pelo índice cego.
 * Usuário nunca é apagado: a exclusão de conta anonimiza (LGPD) e preserva o histórico de pagamentos.
 */
@Entity
@Table(name = "usuario")
public class Usuario extends EntidadeUuid {

    public enum Papel { USUARIO, ADMIN }

    @Column(nullable = false, length = 1024)
    private String nomeCifrado;

    @Column(nullable = false, length = 1024)
    private String emailCifrado;

    @Column(nullable = false, length = 64)
    private String emailIndice;

    @Column(nullable = false, length = 100)
    private String senhaHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Papel papel = Papel.USUARIO;

    @Column(nullable = false, length = 5)
    private String idioma = "pt";

    /** Aumenta ao trocar a senha ou excluir a conta: todo token emitido antes deixa de valer. */
    @Column(nullable = false)
    private int versaoToken;

    private Instant emailConfirmadoEm;
    private Instant anonimizadoEm;

    @Column(nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(nullable = false)
    private Instant atualizadoEm;

    @Version
    private Integer versao;

    protected Usuario() {
    }

    public Usuario(String nomeCifrado, String emailCifrado, String emailIndice, String senhaHash, String idioma) {
        super(UUID.randomUUID());
        this.nomeCifrado = nomeCifrado;
        this.emailCifrado = emailCifrado;
        this.emailIndice = emailIndice;
        this.senhaHash = senhaHash;
        this.idioma = idioma;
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

    public void trocarSenha(String novoHash) {
        this.senhaHash = novoHash;
        this.versaoToken++;
    }

    public void confirmarEmail() {
        if (emailConfirmadoEm == null) {
            emailConfirmadoEm = Instant.now();
        }
    }

    /** Apaga os dados pessoais e invalida todas as sessões. O registro fica para o histórico. */
    public void anonimizar(String nomeCifradoNovo, String emailCifradoNovo) {
        this.nomeCifrado = nomeCifradoNovo;
        this.emailCifrado = emailCifradoNovo;
        this.emailIndice = "excluida:" + getId();       // libera o e-mail para uma conta nova
        this.senhaHash = "!";                             // não é um hash BCrypt: nenhuma senha confere
        this.versaoToken++;
        this.anonimizadoEm = Instant.now();
    }

    public boolean ativo() {
        return anonimizadoEm == null;
    }

    public String getNomeCifrado() {
        return nomeCifrado;
    }

    public String getEmailCifrado() {
        return emailCifrado;
    }

    public String getSenhaHash() {
        return senhaHash;
    }

    public Papel getPapel() {
        return papel;
    }

    public String getIdioma() {
        return idioma;
    }

    public int getVersaoToken() {
        return versaoToken;
    }

    public Instant getEmailConfirmadoEm() {
        return emailConfirmadoEm;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }
}
