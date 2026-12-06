package br.com.saboresdomundo.api.premium;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.saboresdomundo.api.IntegracaoBase;
import br.com.saboresdomundo.api.seguranca.Segredos;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Avisos do provedor de pagamento: assinatura conferida, janela contra replay e o mesmo aviso uma vez só. */
class WebhookTest extends IntegracaoBase {

    private static final String SEGREDO = "teste-webhook-segredo";   // o mesmo do application-teste.yml

    @Autowired
    JdbcTemplate jdbc;

    private int enviar(String provedor, String corpo, String assinatura) throws Exception {
        var pedido = MockMvcRequestBuilders.post("/webhooks/" + provedor)
                .contentType(MediaType.APPLICATION_JSON).content(corpo);
        if (assinatura != null) {
            pedido.header("X-Sabores-Assinatura", assinatura);
        }
        return mvc.perform(pedido).andReturn().getResponse().getStatus();
    }

    private static String assinar(String corpo, long segundos) {
        return "t=" + segundos + ",v1=" + Segredos.hmacSha256Hex(SEGREDO, segundos + "." + corpo);
    }

    @Test
    void avisoValidoAplicaUmaVezSo() throws Exception {
        String corpo = "{\"id\":\"evt-teste-1\",\"tipo\":\"assinatura.ativada\",\"idExterno\":\"nao-existe\"}";
        long agora = Instant.now().getEpochSecond();
        assertThat(enviar("demo", corpo, assinar(corpo, agora))).isEqualTo(200);
        assertThat(enviar("demo", corpo, assinar(corpo, agora))).as("repetido também responde 200").isEqualTo(200);
        Integer eventos = jdbc.queryForObject(
                "SELECT count(*) FROM evento_pagamento WHERE provedor = 'demo' AND evento_id = 'evt-teste-1'", Integer.class);
        assertThat(eventos).isEqualTo(1);
    }

    @Test
    void assinaturaErradaVelhaOuAusenteDa401() throws Exception {
        String corpo = "{\"id\":\"evt-teste-2\",\"tipo\":\"assinatura.ativada\",\"idExterno\":\"x\"}";
        long agora = Instant.now().getEpochSecond();
        assertThat(enviar("demo", corpo, null)).isEqualTo(401);
        assertThat(enviar("demo", corpo, "t=" + agora + ",v1=" + "0".repeat(64))).isEqualTo(401);
        assertThat(enviar("demo", corpo, assinar(corpo, agora - 3600))).as("replay de 1 hora atrás").isEqualTo(401);
        assertThat(enviar("demo", corpo.replace("ativada", "renovada"), assinar(corpo, agora)))
                .as("corpo trocado depois de assinado").isEqualTo(401);
    }

    @Test
    void provedorDesconhecidoDa404() throws Exception {
        assertThat(enviar("qualquer", "{}", "t=1,v1=0")).isEqualTo(404);
    }
}
