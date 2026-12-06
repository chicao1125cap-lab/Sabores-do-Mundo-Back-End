package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.seguranca.RotasPublicas;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * O front do artifact não chama nenhuma rota de "renovar": ele só usa cookies. Então a renovação acontece
 * aqui, sem o front perceber: se o cookie de acesso faltou ou venceu e existe um de renovação válido, o
 * pedido ganha cookies novos e segue autenticado.
 *
 * Também é o leitor do token (BearerTokenResolver): o Spring Security lê o JWT do cookie, não do cabeçalho.
 */
public class RenovacaoSilenciosaFilter extends OncePerRequestFilter implements BearerTokenResolver {

    private static final String ATRIBUTO = RenovacaoSilenciosaFilter.class.getName() + ".acesso";

    private final JwtDecoder decoder;
    private final TokenService tokenService;
    private final CookiesDeSessao cookies;

    public RenovacaoSilenciosaFilter(JwtDecoder decoder, TokenService tokenService, CookiesDeSessao cookies) {
        this.decoder = decoder;
        this.tokenService = tokenService;
        this.cookies = cookies;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (RotasPublicas.ehPublica(req)) {
            // Rota pública não lê token nem renova: um cookie velho nunca impede o login ou o catálogo.
            req.setAttribute(ATRIBUTO, "");
            chain.doFilter(req, res);
            return;
        }
        String acesso = CookiesDeSessao.ler(req, CookiesDeSessao.ACESSO);
        if (!acessoValido(acesso)) {
            String renovacao = CookiesDeSessao.ler(req, CookiesDeSessao.RENOVACAO);
            Optional<String> novo = renovacao == null ? Optional.empty() : tokenService.renovar(renovacao, res);
            if (novo.isEmpty() && renovacao != null) {
                cookies.apagar(res);
            }
            // Vazio = segue como visitante: a rota fechada responde 401 e o front entende "deslogado".
            req.setAttribute(ATRIBUTO, novo.orElse(""));
        }
        chain.doFilter(req, res);
    }

    /** Leitor do JWT para o Spring Security: o renovado neste pedido, ou o do cookie. */
    @Override
    public String resolve(HttpServletRequest req) {
        Object renovado = req.getAttribute(ATRIBUTO);
        if (renovado instanceof String s) {
            return s.isEmpty() ? null : s;
        }
        return CookiesDeSessao.ler(req, CookiesDeSessao.ACESSO);
    }

    private boolean acessoValido(String jwt) {
        if (jwt == null) {
            return false;
        }
        try {
            decoder.decode(jwt);
            return true;
        } catch (JwtException e) {
            return false;
        }
    }
}
