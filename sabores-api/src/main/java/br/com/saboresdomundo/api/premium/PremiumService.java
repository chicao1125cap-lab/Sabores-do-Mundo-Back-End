package br.com.saboresdomundo.api.premium;

import br.com.saboresdomundo.api.comum.ApiException;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * O único lugar que decide se alguém pode usar um recurso Premium. Toda rota ou gravação de recurso
 * Premium passa por aqui. O front só mostra cadeados; quem bloqueia de verdade é este serviço.
 */
@Service
public class PremiumService {

    private final AssinaturaRepository assinaturas;

    public PremiumService(AssinaturaRepository assinaturas) {
        this.assinaturas = assinaturas;
    }

    @Transactional(readOnly = true)
    public boolean ehAssinante(UUID usuarioId) {
        return assinaturas.liberaPremium(usuarioId, Instant.now());
    }

    /** Hoje todos os planos liberam todos os recursos; um plano parcial muda só este método. */
    public boolean pode(UUID usuarioId, Recurso recurso) {
        return ehAssinante(usuarioId);
    }

    public void exigir(UUID usuarioId, Recurso recurso) {
        if (!pode(usuarioId, recurso)) {
            throw ApiException.premiumNecessario(recurso.name());
        }
    }

    /** Resumo para o app: ativo, situação, até quando vale e quais recursos estão liberados. */
    @Transactional(readOnly = true)
    public Map<String, Object> situacao(UUID usuarioId) {
        Instant agora = Instant.now();
        List<Assinatura> todas = assinaturas.findByUsuarioIdOrderByCriadoEmDesc(usuarioId);
        Assinatura vigente = todas.stream().filter(a -> a.liberaPremium(agora)).findFirst().orElse(null);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ativo", vigente != null);
        r.put("situacao", vigente == null ? null : vigente.getSituacao().name());
        r.put("plano", vigente == null ? null : vigente.getPlanoId());
        r.put("validaAte", vigente == null ? null : vigente.getValidaAte());
        r.put("recursos", vigente == null ? List.of() : Arrays.stream(Recurso.values()).map(Enum::name).toList());
        return r;
    }
}
