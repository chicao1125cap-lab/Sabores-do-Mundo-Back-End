package br.com.saboresdomundo.api.premium;

import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PremiumController {

    record Compra(@NotBlank @Size(max = 30) String planoId) {
    }

    private final AssinaturaService assinaturas;
    private final PremiumService premium;

    PremiumController(AssinaturaService assinaturas, PremiumService premium) {
        this.assinaturas = assinaturas;
        this.premium = premium;
    }

    /** Planos e preços, para a tela de planos (pública: o visitante também vê). */
    @GetMapping("/publico/planos")
    List<Map<String, Object>> planos(@RequestParam(defaultValue = "BRL") String moeda) {
        if (!moeda.equals("BRL") && !moeda.equals("USD")) {
            throw ApiException.dadosInvalidos("Moeda inválida.");
        }
        return assinaturas.planos(moeda);
    }

    @GetMapping("/app/assinatura")
    Map<String, Object> minha(@AuthenticationPrincipal UsuarioAutenticado eu) {
        return premium.situacao(eu.id());
    }

    /** O preço NÃO vem do pedido: só o id do plano. O valor sai do banco. */
    @PostMapping("/app/assinatura/comprar")
    Map<String, Object> comprar(@AuthenticationPrincipal UsuarioAutenticado eu, @Valid @RequestBody Compra corpo) {
        return assinaturas.comprar(eu.id(), corpo.planoId());
    }

    @PostMapping("/app/assinatura/cancelar")
    ResponseEntity<Void> cancelar(@AuthenticationPrincipal UsuarioAutenticado eu) {
        assinaturas.cancelar(eu.id());
        return ResponseEntity.noContent().build();
    }

    /** Avisos do provedor de pagamento. Sem CSRF e sem login: quem prova a origem é a assinatura do aviso. */
    @PostMapping("/webhooks/{provedor}")
    ResponseEntity<Void> aviso(@PathVariable String provedor, @RequestBody String corpo, HttpServletRequest req) {
        String cabecalho = assinaturas.cabecalhoDoProvedor(provedor).orElseThrow(ApiException::naoEncontrado);
        assinaturas.receberAviso(provedor, corpo, req.getHeader(cabecalho));
        return ResponseEntity.ok().build();
    }
}
