package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.auth.AuthDtos.UsuarioPublico;
import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.config.SaboresProperties;
import br.com.saboresdomundo.api.conta.Consentimento;
import br.com.saboresdomundo.api.conta.ConsentimentoRepository;
import br.com.saboresdomundo.api.conta.ContaService;
import br.com.saboresdomundo.api.conta.Usuario;
import br.com.saboresdomundo.api.conta.UsuarioRepository;
import br.com.saboresdomundo.api.email.OutboxService;
import br.com.saboresdomundo.api.seguranca.Cripto;
import br.com.saboresdomundo.api.seguranca.IndiceCego;
import br.com.saboresdomundo.api.seguranca.Limitador;
import br.com.saboresdomundo.api.seguranca.Segredos;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Regras de conta: cadastro, login, sair, nova senha, confirmação de e-mail e exclusão. */
@Service
public class AuthService {

    private static final Duration JANELA_FALHAS = Duration.ofMinutes(15);

    private final UsuarioRepository usuarios;
    private final ConsentimentoRepository consentimentos;
    private final LinkEmailRepository links;
    private final TokenService tokens;
    private final CookiesDeSessao cookies;
    private final PasswordEncoder senhas;
    private final Cripto cripto;
    private final IndiceCego indice;
    private final OutboxService outbox;
    private final Limitador limitador;
    private final ContaService contas;
    private final SaboresProperties props;
    /** Hash de uma senha aleatória: o login de e-mail inexistente gasta o mesmo tempo que o de senha errada. */
    private final String hashFalso;

    public AuthService(UsuarioRepository usuarios, ConsentimentoRepository consentimentos, LinkEmailRepository links,
                       TokenService tokens, CookiesDeSessao cookies, PasswordEncoder senhas, Cripto cripto,
                       IndiceCego indice, OutboxService outbox, Limitador limitador, ContaService contas,
                       SaboresProperties props) {
        this.usuarios = usuarios;
        this.consentimentos = consentimentos;
        this.links = links;
        this.tokens = tokens;
        this.cookies = cookies;
        this.senhas = senhas;
        this.cripto = cripto;
        this.indice = indice;
        this.outbox = outbox;
        this.limitador = limitador;
        this.contas = contas;
        this.props = props;
        this.hashFalso = senhas.encode(Segredos.tokenAleatorio());
    }

    /**
     * Cadastro. O front só deixa enviar com os Termos e a Política aceitos, então o aceite fica registrado
     * aqui, com a versão de cada documento. E-mail já usado = 409 (o front mostra "e-mail já cadastrado").
     */
    @Transactional
    public UsuarioPublico cadastrar(AuthDtos.Cadastro c, HttpServletResponse res) {
        String email = IndiceCego.normalizarEmail(c.email());
        String idx = indice.deEmail(email);
        if (usuarios.existsByEmailIndice(idx)) {
            throw ApiException.conflito("email-em-uso", "Já existe uma conta com este e-mail.");
        }
        String idioma = c.idioma() == null ? "pt" : c.idioma();
        Usuario u = usuarios.save(new Usuario(cripto.cifrar(c.name().trim()), cripto.cifrar(email), idx,
                senhas.encode(c.password()), idioma));
        consentimentos.save(new Consentimento(u.getId(), Consentimento.Documento.TERMOS, props.app().versaoTermos()));
        consentimentos.save(new Consentimento(u.getId(), Consentimento.Documento.PRIVACIDADE,
                props.app().versaoPrivacidade()));
        enviarLink(u, email, LinkEmail.Finalidade.CONFIRMAR_EMAIL, Duration.ofHours(48),
                OutboxService.Modelo.CONFIRMAR_EMAIL, "/confirmar-email");
        tokens.abrirSessao(u, res);
        return contas.publico(u);
    }

    /** Login. Errou a senha ou o e-mail não existe: a mesma resposta 401, no mesmo tempo. */
    @Transactional
    public UsuarioPublico entrar(AuthDtos.Login l, HttpServletResponse res) {
        String idx = indice.deEmail(l.email());
        String chaveFalhas = "falhas-login:" + idx;
        if (limitador.esgotado(chaveFalhas)) {
            throw ApiException.muitasTentativas(JANELA_FALHAS.toSeconds());
        }
        Usuario u = usuarios.findByEmailIndice(idx).filter(Usuario::ativo).orElse(null);
        boolean confere = senhas.matches(l.password(), u == null ? hashFalso : u.getSenhaHash());
        if (u == null || !confere) {
            limitador.consumir(chaveFalhas, props.limites().falhasDeLoginPorConta(), JANELA_FALHAS);
            throw ApiException.naoAutorizado("credenciais-invalidas", "E-mail ou senha incorretos.");
        }
        tokens.abrirSessao(u, res);
        return contas.publico(u);
    }

    public void sair(String tokenRenovacao, HttpServletResponse res) {
        tokens.encerrar(tokenRenovacao);
        cookies.apagar(res);
    }

    /** Sempre responde igual, exista ou não a conta: não revela quem está cadastrado. */
    @Transactional
    public void pedirNovaSenha(String emailInformado) {
        String email = IndiceCego.normalizarEmail(emailInformado);
        usuarios.findByEmailIndice(indice.deEmail(email)).filter(Usuario::ativo).ifPresent(u ->
                enviarLink(u, email, LinkEmail.Finalidade.REDEFINIR_SENHA, Duration.ofHours(1),
                        OutboxService.Modelo.REDEFINIR_SENHA, "/nova-senha"));
    }

    /** Troca a senha pelo link do e-mail e derruba todas as sessões abertas (inclusive a de quem roubou). */
    @Transactional
    public void definirNovaSenha(AuthDtos.NovaSenha n) {
        LinkEmail link = usarLink(n.token(), LinkEmail.Finalidade.REDEFINIR_SENHA);
        Usuario u = usuarios.findById(link.getUsuarioId()).filter(Usuario::ativo)
                .orElseThrow(() -> linkInvalido());
        u.trocarSenha(senhas.encode(n.password()));
        tokens.encerrarTodas(u.getId());
    }

    @Transactional
    public void confirmarEmail(String token) {
        LinkEmail link = usarLink(token, LinkEmail.Finalidade.CONFIRMAR_EMAIL);
        usuarios.findById(link.getUsuarioId()).filter(Usuario::ativo).ifPresent(Usuario::confirmarEmail);
    }

    /** Exclusão pedida pelo app: confere a senha de novo antes (o front já pede a senha nessa tela). */
    @Transactional
    public void excluirConta(UUID usuarioId, String senha, HttpServletResponse res) {
        Usuario u = usuarios.findById(usuarioId).filter(Usuario::ativo)
                .orElseThrow(() -> ApiException.naoAutorizado("credenciais-invalidas", "Senha incorreta."));
        if (!senhas.matches(senha, u.getSenhaHash())) {
            throw ApiException.naoAutorizado("credenciais-invalidas", "Senha incorreta.");
        }
        contas.excluir(u);
        cookies.apagar(res);
    }

    private void enviarLink(Usuario u, String email, LinkEmail.Finalidade finalidade, Duration validade,
                            OutboxService.Modelo modelo, String caminho) {
        String bruto = Segredos.tokenAleatorio();
        links.save(new LinkEmail(u.getId(), finalidade, Segredos.sha256(bruto), validade));
        String link = props.app().urlFront() + caminho + "?token=" + bruto;
        outbox.enfileirar(email, modelo, u.getIdioma(), Map.of("link", link));
    }

    private LinkEmail usarLink(String bruto, LinkEmail.Finalidade finalidade) {
        LinkEmail link = links.buscarParaUsar(Segredos.sha256(bruto)).orElseThrow(this::linkInvalido);
        Instant agora = Instant.now();
        if (!link.usavel(finalidade, agora)) {
            throw linkInvalido();
        }
        link.usar(agora);
        return link;
    }

    private ApiException linkInvalido() {
        return new ApiException(HttpStatus.BAD_REQUEST, "link-invalido", "Link inválido",
                "Este link expirou ou já foi usado. Peça outro.", null, null);
    }
}
