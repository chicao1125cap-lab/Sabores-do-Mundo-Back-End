package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.conta.Usuario;
import br.com.saboresdomundo.api.conta.UsuarioRepository;
import br.com.saboresdomundo.api.seguranca.Segredos;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Emite e renova sessões.
 * Acesso: JWT curto (15 min) com o id da conta e a versão do token.
 * Renovação: token aleatório rotativo; no banco só o hash.
 */
@Service
public class TokenService {

    private static final Logger LOG = LoggerFactory.getLogger(TokenService.class);
    /** Dois pedidos paralelos do mesmo aparelho podem usar o mesmo token de renovação: isso não é roubo. */
    static final Duration JANELA_DE_CORRIDA = Duration.ofSeconds(30);

    private final JwtEncoder encoder;
    private final TokenRenovacaoRepository tokens;
    private final UsuarioRepository usuarios;
    private final CookiesDeSessao cookies;

    public TokenService(JwtEncoder encoder, TokenRenovacaoRepository tokens, UsuarioRepository usuarios,
                        CookiesDeSessao cookies) {
        this.encoder = encoder;
        this.tokens = tokens;
        this.usuarios = usuarios;
        this.cookies = cookies;
    }

    /** Nova sessão (login, cadastro): família nova de tokens de renovação. */
    @Transactional
    public void abrirSessao(Usuario u, HttpServletResponse res) {
        cookies.gravarAcesso(res, emitirAcesso(u.getId(), u.getVersaoToken(), u.getPapel().name()));
        cookies.gravarRenovacao(res, emitirRenovacao(u.getId(), UUID.randomUUID(), u.getVersaoToken()));
    }

    /**
     * Troca um token de renovação por cookies novos. Devolve o JWT de acesso novo, para o pedido atual
     * já seguir autenticado, ou vazio se o token não vale (aí os cookies são apagados).
     */
    @Transactional
    public Optional<String> renovar(String tokenBruto, HttpServletResponse res) {
        Instant agora = Instant.now();
        Optional<TokenRenovacao> achado = tokens.buscarParaRenovar(Segredos.sha256(tokenBruto));
        if (achado.isEmpty()) {
            return Optional.empty();
        }
        TokenRenovacao t = achado.get();
        Optional<Integer> versaoAtual = usuarios.versaoTokenSeAtivo(t.getUsuarioId());
        if (versaoAtual.isEmpty() || versaoAtual.get() != t.getVersaoToken()) {
            return Optional.empty();   // conta excluída ou senha trocada depois da emissão
        }
        String papel = usuarios.findById(t.getUsuarioId()).map(u -> u.getPapel().name()).orElse("USUARIO");

        if (t.valido(agora)) {
            t.marcarUsado(agora);
            String acesso = emitirAcesso(t.getUsuarioId(), t.getVersaoToken(), papel);
            cookies.gravarAcesso(res, acesso);
            cookies.gravarRenovacao(res, emitirRenovacao(t.getUsuarioId(), t.getFamiliaId(), t.getVersaoToken()));
            return Optional.of(acesso);
        }
        if (t.usadoAgoraHaPouco(agora, JANELA_DE_CORRIDA)) {
            // Corrida entre pedidos do mesmo aparelho: o outro pedido já gravou o cookie novo.
            String acesso = emitirAcesso(t.getUsuarioId(), t.getVersaoToken(), papel);
            cookies.gravarAcesso(res, acesso);
            return Optional.of(acesso);
        }
        if (t.getUsadoEm() != null) {
            // Reuso fora da janela: o cookie foi copiado. Derruba a família inteira.
            tokens.revogarFamilia(t.getFamiliaId(), agora);
            LOG.warn("Reuso de token de renovação: família revogada (usuário {})", t.getUsuarioId());
        }
        return Optional.empty();
    }

    /** Sair: revoga a família do token apresentado (só este aparelho). */
    @Transactional
    public void encerrar(String tokenBruto) {
        if (tokenBruto == null) {
            return;
        }
        tokens.buscarParaRenovar(Segredos.sha256(tokenBruto))
                .ifPresent(t -> tokens.revogarFamilia(t.getFamiliaId(), Instant.now()));
    }

    /** Senha trocada, conta excluída: derruba todas as sessões em todos os aparelhos. */
    @Transactional
    public void encerrarTodas(UUID usuarioId) {
        tokens.revogarTodosDoUsuario(usuarioId, Instant.now());
    }

    private String emitirAcesso(UUID usuarioId, int versaoToken, String papel) {
        Instant agora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("sabores-api")
                .subject(usuarioId.toString())
                .issuedAt(agora)
                .expiresAt(agora.plus(cookies.vidaAcesso()))
                .claim("ver", versaoToken)
                .claim("papel", papel)
                .build();
        JwsHeader cabecalho = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(cabecalho, claims)).getTokenValue();
    }

    private String emitirRenovacao(UUID usuarioId, UUID familia, int versaoToken) {
        String bruto = Segredos.tokenAleatorio();
        tokens.save(new TokenRenovacao(usuarioId, familia, Segredos.sha256(bruto), versaoToken,
                cookies.vidaRenovacao()));
        return bruto;
    }
}
