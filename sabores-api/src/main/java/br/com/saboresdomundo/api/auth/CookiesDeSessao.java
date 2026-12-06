package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.config.SaboresProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Os dois cookies da sessão. O front do artifact usa fetch com credentials: "include" e não guarda token
 * nenhum: a sessão vive só nestes cookies.
 * - HttpOnly: o JavaScript da página não lê (um script injetado não rouba a sessão).
 * - Secure: só viaja por HTTPS (desligável só no desenvolvimento local, em http).
 * - SameSite=Strict: o navegador não manda estes cookies em pedidos que nascem em outro site.
 */
@Component
public class CookiesDeSessao {

    public static final String ACESSO = "SM_ACESSO";
    public static final String RENOVACAO = "SM_RENOVACAO";

    private final boolean seguro;
    private final Duration vidaAcesso;
    private final Duration vidaRenovacao;

    public CookiesDeSessao(SaboresProperties props) {
        this.seguro = props.seguranca().cookieSeguro();
        this.vidaAcesso = Duration.ofMinutes(props.seguranca().acessoMinutos());
        this.vidaRenovacao = Duration.ofDays(props.seguranca().renovacaoDias());
    }

    public void gravarAcesso(HttpServletResponse res, String jwt) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(ACESSO, jwt, vidaAcesso).toString());
    }

    public void gravarRenovacao(HttpServletResponse res, String token) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(RENOVACAO, token, vidaRenovacao).toString());
    }

    public void apagar(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(ACESSO, "", Duration.ZERO).toString());
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(RENOVACAO, "", Duration.ZERO).toString());
    }

    public static String ler(HttpServletRequest req, String nome) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (nome.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                return c.getValue();
            }
        }
        return null;
    }

    public Duration vidaRenovacao() {
        return vidaRenovacao;
    }

    public Duration vidaAcesso() {
        return vidaAcesso;
    }

    private ResponseCookie cookie(String nome, String valor, Duration vida) {
        return ResponseCookie.from(nome, valor)
                .httpOnly(true)
                .secure(seguro)
                .sameSite("Strict")
                .path("/")
                .maxAge(vida)
                .build();
    }
}
