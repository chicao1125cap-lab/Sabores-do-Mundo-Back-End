package br.com.saboresdomundo.api.seguranca;

import br.com.saboresdomundo.api.comum.Problemas;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Caça a ids alheios: um usuário logado que recebe muitos 404/403 seguidos provavelmente está testando
 * ids de outras pessoas. Cada 404/403 gasta uma ficha; acabou a cota, os próximos pedidos levam 429.
 */
public class SondagemFilter extends OncePerRequestFilter {

    private final Limitador limitador;
    private final int cota;
    private final ObjectMapper json;

    public SondagemFilter(Limitador limitador, int cota, ObjectMapper json) {
        this.limitador = limitador;
        this.cota = cota;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String chave = chaveDoUsuario();
        if (chave != null && limitador.esgotado(chave)) {
            Problemas.escrever(res, json, HttpStatus.TOO_MANY_REQUESTS, "muitas-tentativas", "Muitas tentativas",
                    "Aguarde um pouco e tente de novo.", 600L);
            return;
        }
        chain.doFilter(req, res);
        int s = res.getStatus();
        if (chave != null && (s == 404 || s == 403)) {
            limitador.consumir(chave, cota, Duration.ofMinutes(10));
        }
    }

    private static String chaveDoUsuario() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof UsuarioAutenticado u) {
            return "sondagem:" + u.id();
        }
        return null;
    }
}
