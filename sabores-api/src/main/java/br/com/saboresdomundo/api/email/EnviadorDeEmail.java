package br.com.saboresdomundo.api.email;

import java.util.Map;

/** Quem entrega o e-mail de fato: SMTP em produção, log no desenvolvimento. */
public interface EnviadorDeEmail {

    void enviar(String destino, OutboxService.Modelo modelo, String idioma, Map<String, String> dados) throws Exception;
}
