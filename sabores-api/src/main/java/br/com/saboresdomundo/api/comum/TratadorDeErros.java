package br.com.saboresdomundo.api.comum;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Único lugar que transforma exceções em respostas. Regra: nunca vazar SQL, nome de tabela, pilha
 * ou dado pessoal, nem na resposta nem no log.
 */
@RestControllerAdvice
public class TratadorDeErros extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(TratadorDeErros.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> api(ApiException e) {
        ResponseEntity.BodyBuilder r = ResponseEntity.status(e.status());
        if (e.tentarDepoisSegundos() != null) {
            r.header(HttpHeaders.RETRY_AFTER, Long.toString(e.tentarDepoisSegundos()));
        }
        return r.body(Problemas.de(e));
    }

    /** UNIQUE ou FK do banco recusou: duplo clique, cadastro repetido, registro com histórico. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ProblemDetail> integridade(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Problemas.criar(HttpStatus.CONFLICT, "conflito",
                "Conflito", "A operação conflita com dados já existentes."));
    }

    /** Duas edições ao mesmo tempo do mesmo registro (@Version). */
    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> concorrencia(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Problemas.criar(HttpStatus.CONFLICT,
                "edicao-simultanea", "Conflito", "O registro mudou enquanto você editava. Recarregue e tente de novo."));
    }

    /** Banco fora do ar ou pool esgotado: 503 com Retry-After, em vez de 500. */
    @ExceptionHandler({CannotGetJdbcConnectionException.class, DataAccessResourceFailureException.class})
    ResponseEntity<ProblemDetail> bancoIndisponivel(RuntimeException e) {
        LOG.warn("Banco indisponível: {}", e.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "15")
                .body(Problemas.criar(HttpStatus.SERVICE_UNAVAILABLE, "indisponivel", "Serviço indisponível",
                        "Tente novamente em instantes."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> inesperado(Exception e) {
        LOG.error("Erro inesperado", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Problemas.criar(
                HttpStatus.INTERNAL_SERVER_ERROR, "erro-interno", "Erro interno",
                "Tivemos um problema do nosso lado. Tente novamente em alguns minutos."));
    }

    /** Validação (@Valid): diz quais campos falharam, sem repetir o valor enviado. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        List<Map<String, String>> campos = e.getBindingResult().getFieldErrors().stream()
                .map(f -> Map.of("campo", f.getField(),
                        "mensagem", f.getDefaultMessage() == null ? "inválido" : f.getDefaultMessage()))
                .toList();
        ProblemDetail p = Problemas.criar(HttpStatus.BAD_REQUEST, "dados-invalidos", "Dados inválidos",
                "Alguns campos não foram aceitos.");
        p.setProperty("campos", campos);
        return ResponseEntity.badRequest().body(p);
    }

    /** Padroniza os erros do Spring MVC (JSON malformado, método errado...) no mesmo formato. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        HttpStatus s = HttpStatus.resolve(status.value());
        if (s == null) {
            s = HttpStatus.BAD_REQUEST;
        }
        // Arquivo acima do limite (MaxUploadSizeExceededException) chega aqui como 413.
        ProblemDetail p = Problemas.criar(s, s.is4xxClientError() ? "pedido-invalido" : "erro-interno",
                s.getReasonPhrase(), s.is4xxClientError() ? "O pedido não pôde ser processado." : "Erro interno.");
        return ResponseEntity.status(s).headers(headers).body(p);
    }
}
