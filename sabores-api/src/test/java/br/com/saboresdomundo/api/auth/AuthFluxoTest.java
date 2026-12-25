package br.com.saboresdomundo.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.saboresdomundo.api.IntegracaoBase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** O contrato que o front do artifact usa (modo remoto), de ponta a ponta, com CSRF e cookies reais. */
class AuthFluxoTest extends IntegracaoBase {

    private static final String SENHA = "senha-forte-123";

    @Test
    void cadastroLoginMeLogout() throws Exception {
        String email = emailNovo();
        Navegador n = navegador();

        assertThat(n.get("/auth/me").getResponse().getStatus()).isEqualTo(401);
        assertThat(n.cookie("XSRF-TOKEN")).as("o 1º pedido já entrega o token CSRF").isNotBlank();

        MvcResult cadastro = n.post("/auth/register", Map.of("name", "Ana", "email", email, "password", SENHA));
        assertThat(cadastro.getResponse().getStatus()).isEqualTo(200);
        assertThat(corpo(cadastro).at("/user/email").asText()).isEqualTo(email);
        assertThat(corpo(cadastro).at("/user/id").asText()).isNotBlank();
        assertThat(n.cookie(CookiesDeSessao.ACESSO)).isNotBlank();
        assertThat(n.cookie(CookiesDeSessao.RENOVACAO)).isNotBlank();
        String setCookie = String.join("\n", cadastro.getResponse().getHeaders("Set-Cookie"));
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Strict");

        MvcResult eu = n.get("/auth/me");
        assertThat(eu.getResponse().getStatus()).isEqualTo(200);
        assertThat(corpo(eu).at("/user/name").asText()).isEqualTo("Ana");

        assertThat(n.post("/auth/logout", "{}").getResponse().getStatus()).isEqualTo(204);
        assertThat(n.get("/auth/me").getResponse().getStatus()).isEqualTo(401);

        assertThat(n.post("/auth/login", Map.of("email", email, "password", SENHA)).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(n.get("/auth/me").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void pedidoSemCabecalhoCsrfEhRecusado() throws Exception {
        Navegador n = navegador();
        n.get("/auth/me");
        MvcResult r = n.semCsrf().post("/auth/register",
                Map.of("name", "Ana", "email", emailNovo(), "password", SENHA));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void emailRepetidoDa409ESenhaErradaDa401() throws Exception {
        String email = emailNovo();
        navegador().cadastrado(email, SENHA);

        Navegador outro = navegador();
        outro.get("/auth/me");
        assertThat(outro.post("/auth/register", Map.of("name", "Bia", "email", email.toUpperCase(), "password", SENHA))
                .getResponse().getStatus()).as("e-mail igual com outra caixa").isEqualTo(409);
        assertThat(outro.post("/auth/login", Map.of("email", email, "password", "errada-123"))
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(outro.post("/auth/login", Map.of("email", emailNovo(), "password", SENHA))
                .getResponse().getStatus()).as("conta inexistente responde igual").isEqualTo(401);
    }

    @Test
    void dadosInvalidosDao400() throws Exception {
        Navegador n = navegador();
        n.get("/auth/me");
        MvcResult r = n.post("/auth/register", Map.of("name", "A", "email", "nao-e-email", "password", "123"));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentType()).contains("application/problem+json");
    }

    @Test
    void cookieDeAcessoVelhoNaoImpedeLogin() throws Exception {
        String email = emailNovo();
        Navegador n = navegador().cadastrado(email, SENHA);
        n.definirCookie(CookiesDeSessao.ACESSO, "lixo.que.nao.e.jwt");
        n.apagarCookie(CookiesDeSessao.RENOVACAO);
        assertThat(n.post("/auth/login", Map.of("email", email, "password", SENHA)).getResponse().getStatus())
                .isEqualTo(200);
    }

    @Test
    void renovacaoSilenciosaTrocaOsCookies() throws Exception {
        Navegador n = navegador().cadastrado(emailNovo(), SENHA);
        String renovacaoAntiga = n.cookie(CookiesDeSessao.RENOVACAO);
        n.apagarCookie(CookiesDeSessao.ACESSO);   // simula o cookie de 15 min vencido

        assertThat(n.get("/auth/me").getResponse().getStatus()).isEqualTo(200);
        assertThat(n.cookie(CookiesDeSessao.ACESSO)).isNotBlank();
        assertThat(n.cookie(CookiesDeSessao.RENOVACAO)).isNotEqualTo(renovacaoAntiga);
    }

    @Test
    void excluirContaPedeSenhaEDepoisNaoEntraMais() throws Exception {
        String email = emailNovo();
        Navegador n = navegador().cadastrado(email, SENHA);
        assertThat(n.post("/auth/delete-account", Map.of("password", "errada-123")).getResponse().getStatus())
                .isEqualTo(401);
        assertThat(n.post("/auth/delete-account", Map.of("password", SENHA)).getResponse().getStatus())
                .isEqualTo(204);
        assertThat(n.get("/auth/me").getResponse().getStatus()).isEqualTo(401);
        Navegador outro = navegador();
        outro.get("/auth/me");
        assertThat(outro.post("/auth/login", Map.of("email", email, "password", SENHA)).getResponse().getStatus())
                .isEqualTo(401);
    }

    @Test
    void cabecalhosDeSegurancaECors() throws Exception {
        MvcResult r = navegador().get("/publico/planos");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(r.getResponse().getHeader("Content-Security-Policy")).contains("frame-ancestors 'none'");
        assertThat(r.getResponse().getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(r.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");

        MvcResult estranho = mvc.perform(MockMvcRequestBuilders.options("/auth/login")
                .header("Origin", "https://site-estranho.example")
                .header("Access-Control-Request-Method", "POST")).andReturn();
        assertThat(estranho.getResponse().getStatus()).isEqualTo(403);

        MvcResult front = mvc.perform(MockMvcRequestBuilders.options("/auth/login")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")).andReturn();
        assertThat(front.getResponse().getHeader("Access-Control-Allow-Credentials")).isEqualTo("true");
    }
}
