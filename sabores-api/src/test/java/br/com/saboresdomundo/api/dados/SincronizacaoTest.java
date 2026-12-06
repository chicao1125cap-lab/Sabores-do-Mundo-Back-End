package br.com.saboresdomundo.api.dados;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.saboresdomundo.api.IntegracaoBase;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** Sincronização entre aparelhos: idempotência, isolamento entre contas, Premium no servidor, apagados. */
class SincronizacaoTest extends IntegracaoBase {

    private static final String SENHA = "senha-forte-123";

    @SafeVarargs
    private static Map<String, Object> lote(Map<String, Object>... itens) {
        return Map.of("itens", List.of(itens));
    }

    private static Map<String, Object> item(String tipo, String chave, int versaoBase, Object dados, boolean apagado) {
        return Map.of("tipo", tipo, "chave", chave, "versaoBase", versaoBase, "dados", dados, "apagado", apagado);
    }

    private JsonNode sincronizar(Navegador n, Map<String, Object> lote) throws Exception {
        MvcResult r = n.post("/app/dados/sincronizar", lote);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return corpo(r).get("resultados");
    }

    private JsonNode mudancas(Navegador n, long desde) throws Exception {
        MvcResult r = n.get("/app/dados/mudancas?desde=" + desde);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return corpo(r);
    }

    @Test
    void reenvioNaoDuplicaEOutraContaNaoVe() throws Exception {
        Navegador ana = navegador().cadastrado(emailNovo(), SENHA);
        Navegador beto = navegador().cadastrado(emailNovo(), SENHA);

        JsonNode r1 = sincronizar(ana, lote(item("FAVORITO", "br-feijoada", 0, Map.of(), false)));
        assertThat(r1.get(0).get("status").asText()).isEqualTo("aplicado");
        assertThat(r1.get(0).get("versao").asInt()).isEqualTo(1);

        JsonNode r2 = sincronizar(ana, lote(item("FAVORITO", "br-feijoada", 0, Map.of(), false)));
        assertThat(r2.get(0).get("versao").asInt()).as("reenvio igual não cria versão nova").isEqualTo(1);

        JsonNode daAna = mudancas(ana, 0);
        assertThat(daAna.get("itens")).hasSize(1);
        assertThat(mudancas(beto, 0).get("itens")).as("isolamento entre contas").isEmpty();
    }

    @Test
    void donoVemDoTokenNuncaDoCorpo() throws Exception {
        Navegador ana = navegador().cadastrado(emailNovo(), SENHA);
        Navegador beto = navegador().cadastrado(emailNovo(), SENHA);
        String idDoBeto = corpo(beto.get("/auth/me")).at("/user/id").asText();

        String loteComDonoFalso = """
                {"itens":[{"tipo":"FAVORITO","chave":"it-lasanha","versaoBase":0,"dados":{},"apagado":false,
                "usuarioId":"%s"}],"usuarioId":"%s"}""".formatted(idDoBeto, idDoBeto);
        assertThat(ana.post("/app/dados/sincronizar", loteComDonoFalso).getResponse().getStatus()).isEqualTo(200);

        assertThat(mudancas(beto, 0).get("itens")).isEmpty();
        assertThat(mudancas(ana, 0).get("itens")).hasSize(1);
    }

    @Test
    void recursoPremiumSoComAssinatura() throws Exception {
        Navegador ana = navegador().cadastrado(emailNovo(), SENHA);
        JsonNode recusado = sincronizar(ana, lote(item("GELADEIRA", "fam-arroz", 0, Map.of(), false)));
        assertThat(recusado.get(0).get("status").asText()).isEqualTo("recusado");
        assertThat(recusado.get(0).get("motivo").asText()).isEqualTo("premium-necessario");

        // Provedor demo: "assinar" abre um teste grátis de 7 dias.
        assertThat(ana.post("/app/assinatura/comprar", Map.of("planoId", "MENSAL_BRL")).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(ana.post("/app/assinatura/comprar", Map.of("planoId", "MENSAL_BRL")).getResponse().getStatus())
                .as("não assina duas vezes").isEqualTo(409);

        JsonNode aceito = sincronizar(ana, lote(item("GELADEIRA", "fam-arroz", 0, Map.of(), false)));
        assertThat(aceito.get(0).get("status").asText()).isEqualTo("aplicado");
    }

    @Test
    void apagarDeixaMarcaParaOsOutrosAparelhos() throws Exception {
        Navegador ana = navegador().cadastrado(emailNovo(), SENHA);
        sincronizar(ana, lote(item("FAVORITO", "jp-ramen", 0, Map.of(), false)));
        long cursor = mudancas(ana, 0).get("cursor").asLong();

        JsonNode r = sincronizar(ana, lote(item("FAVORITO", "jp-ramen", 1, Map.of(), true)));
        assertThat(r.get(0).get("status").asText()).isEqualTo("aplicado");

        JsonNode depois = mudancas(ana, cursor);
        assertThat(depois.get("itens")).hasSize(1);
        assertThat(depois.get("itens").get(0).get("apagado").asBoolean()).isTrue();
    }

    @Test
    void chaveEConteudoInvalidosSaoRecusadosECorpoGrandeDa413() throws Exception {
        Navegador ana = navegador().cadastrado(emailNovo(), SENHA);
        JsonNode r = sincronizar(ana, lote(
                item("FAVORITO", "../../etc/passwd", 0, Map.of(), false),
                item("ANOTACAO", "br-feijoada", 0, Map.of("texto", 123), false)));
        assertThat(r.get(0).get("status").asText()).isEqualTo("recusado");
        assertThat(r.get(1).get("status").asText()).isEqualTo("recusado");

        String enorme = "{\"itens\":[],\"x\":\"" + "a".repeat(70_000) + "\"}";
        assertThat(ana.post("/app/dados/sincronizar", enorme).getResponse().getStatus()).isEqualTo(413);
    }

    @Test
    void semLoginDa401() throws Exception {
        Navegador visitante = navegador();
        visitante.get("/auth/me");
        assertThat(visitante.get("/app/dados/mudancas?desde=0").getResponse().getStatus()).isEqualTo(401);
    }
}
