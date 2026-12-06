package br.com.saboresdomundo.api.tarefas;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Agendador interno. Em hospedagem que desliga o servidor sem acesso (escala a zero), desligue com
 * sabores.tarefas.agendadas=false e chame /interno/tarefas/{nome} pelo agendador do provedor.
 */
@Component
@Profile("!importar")
@ConditionalOnProperty(name = "sabores.tarefas.agendadas", havingValue = "true", matchIfMissing = true)
class Agendador {

    private final TarefasService tarefas;

    Agendador(TarefasService tarefas) {
        this.tarefas = tarefas;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    void emails() {
        tarefas.rodarComSeguranca("emails");
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 60_000)
    void fotos() {
        tarefas.rodarComSeguranca("fotos");
    }

    @Scheduled(cron = "0 7 * * * *")
    void assinaturas() {
        tarefas.rodarComSeguranca("assinaturas");
    }

    @Scheduled(cron = "0 17 3 * * *")
    void limpeza() {
        tarefas.rodarComSeguranca("limpeza");
    }
}
