package br.com.saboresdomundo.api.comum;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

/** Monta e escreve ProblemDetail. Usado pelo TratadorDeErros e pelos filtros (que rodam fora dos controllers). */
public final class Problemas {

    private Problemas() {
    }

    public static URI tipo(String tipo) {
        return URI.create("urn:sabores:erro:" + tipo);
    }

    public static ProblemDetail criar(HttpStatus status, String tipo, String titulo, String detalhe) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detalhe);
        p.setType(tipo(tipo));
        p.setTitle(titulo);
        return p;
    }

    public static ProblemDetail de(ApiException e) {
        ProblemDetail p = criar(e.status(), e.tipo(), e.titulo(), e.getMessage());
        e.extras().forEach(p::setProperty);
        return p;
    }

    /** Escreve direto na resposta (para filtros). Nunca inclui dados do pedido na mensagem. */
    public static void escrever(HttpServletResponse resposta, ObjectMapper json, HttpStatus status, String tipo,
                                String titulo, String detalhe, Long tentarDepoisSegundos) throws IOException {
        if (resposta.isCommitted()) {
            return;
        }
        resposta.setStatus(status.value());
        resposta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        if (tentarDepoisSegundos != null) {
            resposta.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(tentarDepoisSegundos));
        }
        ProblemDetail p = criar(status, tipo, titulo, detalhe);
        json.writeValue(resposta.getOutputStream(), Map.of(
                "type", p.getType().toString(),
                "title", p.getTitle(),
                "status", p.getStatus(),
                "detail", p.getDetail()));
    }
}
