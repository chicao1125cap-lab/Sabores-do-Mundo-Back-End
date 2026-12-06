package br.com.saboresdomundo.api.seguranca;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;

/**
 * CSRF para SPA (padrão da documentação do Spring Security). O front lê o cookie XSRF-TOKEN e devolve o
 * valor no cabeçalho X-XSRF-TOKEN, exatamente o que o código do artifact já faz. Outro site consegue
 * fazer o navegador enviar os cookies, mas não consegue ler o XSRF-TOKEN para pôr no cabeçalho.
 */
public final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {

    private final CsrfTokenRequestHandler simples = new CsrfTokenRequestAttributeHandler();
    private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res, Supplier<CsrfToken> token) {
        xor.handle(req, res, token);
        token.get(); // carrega o token já: o cookie XSRF-TOKEN sai em toda resposta, inclusive no 1º GET
    }

    @Override
    public String resolveCsrfTokenValue(HttpServletRequest req, CsrfToken token) {
        String cabecalho = req.getHeader(token.getHeaderName());
        return (StringUtils.hasText(cabecalho) ? simples : xor).resolveCsrfTokenValue(req, token);
    }
}
