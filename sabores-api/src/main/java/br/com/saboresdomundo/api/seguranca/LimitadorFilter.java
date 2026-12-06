package br.com.saboresdomundo.api.seguranca;

import br.com.saboresdomundo.api.comum.Problemas;
import br.com.saboresdomundo.api.config.SaboresProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Freio por IP, antes de qualquer outra coisa: um limite geral e um mais apertado nas rotas de conta
 * (cadastro, login, recuperação de senha), que são o alvo de quem tenta adivinhar senhas.
 * O IP vem de request.getRemoteAddr(); atrás de proxy, server.forward-headers-strategy=native o corrige.
 */
public class LimitadorFilter extends OncePerRequestFilter {

    private static final Set<String> ROTAS_DE_CONTA = Set.of(
            "/auth/login", "/auth/register", "/auth/password-reset", "/auth/password-reset/confirm",
            "/auth/confirm-email", "/auth/delete-account");

    private final Limitador limitador;
    private final SaboresProperties.Limites limites;
    private final ObjectMapper json;

    public LimitadorFilter(Limitador limitador, SaboresProperties.Limites limites, ObjectMapper json) {
        this.limitador = limitador;
        this.limites = limites;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String ip = req.getRemoteAddr();
        long espera = limitador.consumir("geral:" + ip, limites.geralPorMinutoPorIp(), Duration.ofMinutes(1));
        if (espera == 0 && ROTAS_DE_CONTA.contains(req.getRequestURI())) {
            espera = limitador.consumir("auth:" + ip, limites.authPorMinutoPorIp(), Duration.ofMinutes(1));
        }
        if (espera > 0) {
            Problemas.escrever(res, json, HttpStatus.TOO_MANY_REQUESTS, "muitas-tentativas", "Muitas tentativas",
                    "Aguarde um pouco e tente de novo.", espera);
            return;
        }
        chain.doFilter(req, res);
    }
}
