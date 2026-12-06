package br.com.saboresdomundo.api.tarefas;

import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.config.SaboresProperties;
import br.com.saboresdomundo.api.seguranca.Segredos;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint interno para o agendador do provedor de hospedagem. Segredo errado ou ausente responde 404,
 * como se a rota não existisse. A comparação é em tempo constante (não vaza o segredo pelo tempo).
 */
@RestController
class TarefasController {

    private final TarefasService tarefas;
    private final String segredo;

    TarefasController(TarefasService tarefas, SaboresProperties props) {
        this.tarefas = tarefas;
        this.segredo = props.tarefas().segredo();
    }

    @PostMapping("/interno/tarefas/{nome}")
    Map<String, Object> rodar(@PathVariable String nome,
                              @RequestHeader(value = "X-Tarefa-Segredo", required = false) String enviado) {
        if (enviado == null || !Segredos.iguais(enviado, segredo)) {
            throw ApiException.naoEncontrado();
        }
        int n = tarefas.rodar(nome).orElseThrow(ApiException::naoEncontrado);
        return Map.of("tarefa", nome, "registros", n);
    }
}
