package br.com.saboresdomundo.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base dos testes de integração: a aplicação inteira (filtros de segurança incluídos) contra um PostgreSQL
 * de verdade, descartável, criado pelo Testcontainers. Um banco só para todas as classes (contexto em cache).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("teste")
public abstract class IntegracaoBase {

    @ServiceConnection
    static final PostgreSQLContainer<?> BANCO = new PostgreSQLContainer<>("postgres:17-alpine");

    static {
        BANCO.start();
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    protected Navegador navegador() {
        return new Navegador();
    }

    protected static String emailNovo() {
        return "teste-" + UUID.randomUUID() + "@exemplo.com";
    }

    protected JsonNode corpo(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    /** Imita o navegador: guarda os cookies entre pedidos e devolve o XSRF-TOKEN no cabeçalho, como o front. */
    protected final class Navegador {

        private final Map<String, String> cookies = new HashMap<>();
        private boolean mandarCsrf = true;

        public Navegador semCsrf() {
            mandarCsrf = false;
            return this;
        }

        public String cookie(String nome) {
            return cookies.get(nome);
        }

        public void definirCookie(String nome, String valor) {
            cookies.put(nome, valor);
        }

        public void apagarCookie(String nome) {
            cookies.remove(nome);
        }

        public MvcResult get(String url) throws Exception {
            return executar(MockMvcRequestBuilders.get(url));
        }

        public MvcResult post(String url, Object corpo) throws Exception {
            return executar(MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON)
                    .content(corpo instanceof String s ? s : json.writeValueAsString(corpo)));
        }

        public MvcResult executar(MockHttpServletRequestBuilder pedido) throws Exception {
            cookies.forEach((k, v) -> pedido.cookie(new Cookie(k, v)));
            if (mandarCsrf && cookies.containsKey("XSRF-TOKEN")) {
                pedido.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
            }
            MvcResult r = mvc.perform(pedido).andReturn();
            for (Cookie c : r.getResponse().getCookies()) {
                if (c.getMaxAge() == 0) {
                    cookies.remove(c.getName());
                } else {
                    cookies.put(c.getName(), c.getValue());
                }
            }
            return r;
        }

        /** Abre o app (ganha o XSRF-TOKEN) e cria uma conta nova, já logada. */
        public Navegador cadastrado(String email, String senha) throws Exception {
            get("/auth/me");
            MvcResult r = post("/auth/register", Map.of("name", "Pessoa Teste", "email", email, "password", senha));
            if (r.getResponse().getStatus() != 200) {
                throw new AssertionError("cadastro falhou: " + r.getResponse().getStatus());
            }
            return this;
        }
    }
}
