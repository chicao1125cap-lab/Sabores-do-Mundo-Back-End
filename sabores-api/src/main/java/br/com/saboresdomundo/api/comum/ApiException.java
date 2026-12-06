package br.com.saboresdomundo.api.comum;

import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Erro de negócio com resposta conhecida. Vira um ProblemDetail (RFC 9457) no TratadorDeErros.
 * O "tipo" é estável: o front decide o que mostrar por ele (ex.: premium-necessario abre a tela de planos).
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String tipo;
    private final String titulo;
    private final Map<String, Object> extras;
    private final Long tentarDepoisSegundos;

    public ApiException(HttpStatus status, String tipo, String titulo, String detalhe,
                        Map<String, Object> extras, Long tentarDepoisSegundos) {
        super(detalhe);
        this.status = status;
        this.tipo = tipo;
        this.titulo = titulo;
        this.extras = extras == null ? Map.of() : Map.copyOf(extras);
        this.tentarDepoisSegundos = tentarDepoisSegundos;
    }

    public static ApiException naoEncontrado() {
        return new ApiException(HttpStatus.NOT_FOUND, "nao-encontrado", "Não encontrado",
                "O recurso pedido não existe.", null, null);
    }

    public static ApiException naoAutorizado(String tipo, String detalhe) {
        return new ApiException(HttpStatus.UNAUTHORIZED, tipo, "Não autorizado", detalhe, null, null);
    }

    public static ApiException dadosInvalidos(String detalhe) {
        return new ApiException(HttpStatus.BAD_REQUEST, "dados-invalidos", "Dados inválidos", detalhe, null, null);
    }

    public static ApiException conflito(String tipo, String detalhe) {
        return new ApiException(HttpStatus.CONFLICT, tipo, "Conflito", detalhe, null, null);
    }

    public static ApiException premiumNecessario(String recurso) {
        return new ApiException(HttpStatus.FORBIDDEN, "premium-necessario", "Recurso do plano Premium",
                "Este recurso faz parte do Sabores Premium.", Map.of("recurso", recurso), null);
    }

    public static ApiException muitasTentativas(long segundos) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "muitas-tentativas", "Muitas tentativas",
                "Aguarde um pouco e tente de novo.", null, Math.max(1, segundos));
    }

    public static ApiException indisponivel(String detalhe) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "indisponivel", "Serviço indisponível",
                detalhe, null, 30L);
    }

    public HttpStatus status() {
        return status;
    }

    public String tipo() {
        return tipo;
    }

    public String titulo() {
        return titulo;
    }

    public Map<String, Object> extras() {
        return extras;
    }

    public Long tentarDepoisSegundos() {
        return tentarDepoisSegundos;
    }
}
