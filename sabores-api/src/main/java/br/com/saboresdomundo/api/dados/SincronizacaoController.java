package br.com.saboresdomundo.api.dados;

import br.com.saboresdomundo.api.dados.SincronizacaoDtos.Lote;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.Mudancas;
import br.com.saboresdomundo.api.dados.SincronizacaoDtos.RespostaLote;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/app/dados")
class SincronizacaoController {

    private final SincronizacaoService sincronizacao;

    SincronizacaoController(SincronizacaoService sincronizacao) {
        this.sincronizacao = sincronizacao;
    }

    @PostMapping("/sincronizar")
    RespostaLote sincronizar(@AuthenticationPrincipal UsuarioAutenticado eu, @Valid @RequestBody Lote lote) {
        return new RespostaLote(sincronizacao.sincronizar(eu.id(), lote.itens()));
    }

    @GetMapping("/mudancas")
    Mudancas mudancas(@AuthenticationPrincipal UsuarioAutenticado eu, @RequestParam(defaultValue = "0") long desde) {
        return sincronizacao.mudancas(eu.id(), desde);
    }
}
