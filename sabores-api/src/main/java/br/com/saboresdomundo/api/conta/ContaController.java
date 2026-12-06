package br.com.saboresdomundo.api.conta;

import br.com.saboresdomundo.api.premium.PremiumService;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app")
class ContaController {

    private final ContaService contas;
    private final PremiumService premium;

    ContaController(ContaService contas, PremiumService premium) {
        this.contas = contas;
        this.premium = premium;
    }

    /** O que o app precisa ao abrir: quem é, e o que o plano libera (só para mostrar cadeados). */
    @GetMapping("/eu")
    Map<String, Object> eu(@AuthenticationPrincipal UsuarioAutenticado eu) {
        return Map.of("user", contas.publico(eu.id()), "premium", premium.situacao(eu.id()));
    }

    @GetMapping("/conta/exportar")
    ResponseEntity<Map<String, Object>> exportar(@AuthenticationPrincipal UsuarioAutenticado eu) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"sabores-do-mundo-meus-dados.json\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(contas.exportar(eu.id()));
    }
}
