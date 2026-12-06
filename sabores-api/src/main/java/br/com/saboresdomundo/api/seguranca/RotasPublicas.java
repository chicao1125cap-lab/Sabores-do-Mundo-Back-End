package br.com.saboresdomundo.api.seguranca;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * A ÚNICA lista de rotas abertas. Esqueceu uma rota aqui? Ela fica fechada (o erro seguro).
 * Usada pela configuração de segurança e pelo filtro de renovação: rota pública nunca lê o token, então um
 * cookie vencido ou de senha antiga não atrapalha o login nem o catálogo.
 */
public final class RotasPublicas {

    public static final String[] PADROES = {
            "/auth/register", "/auth/login", "/auth/logout",
            "/auth/password-reset", "/auth/password-reset/confirm", "/auth/confirm-email",
            "/publico/**", "/webhooks/**", "/interno/**",
            "/actuator/health", "/actuator/health/**", "/error"
    };

    public static final RequestMatcher TODAS = new OrRequestMatcher(Arrays.stream(PADROES)
            .map(p -> (RequestMatcher) PathPatternRequestMatcher.withDefaults().matcher(p))
            .toList());

    private RotasPublicas() {
    }

    public static boolean ehPublica(HttpServletRequest req) {
        return TODAS.matches(req);
    }
}
