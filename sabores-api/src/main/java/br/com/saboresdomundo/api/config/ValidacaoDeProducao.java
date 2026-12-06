package br.com.saboresdomundo.api.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Trava de produção: configurações de desenvolvimento que, ligadas em produção, abririam uma brecha.
 * Encontrou alguma, a aplicação NÃO sobe e diz o que corrigir.
 */
@Component
@Profile("prod")
class ValidacaoDeProducao {

    ValidacaoDeProducao(SaboresProperties props,
                        @Value("${sabores.email.modo:}") String modoEmail,
                        @Value("${springdoc.api-docs.enabled:false}") boolean swagger) {
        List<String> erros = new ArrayList<>();
        if ("demo".equalsIgnoreCase(props.pagamento().provedor())) {
            erros.add("sabores.pagamento.provedor=demo libera Premium sem pagamento");
        }
        if (!"smtp".equals(modoEmail)) {
            erros.add("sabores.email.modo precisa ser smtp (o modo log escreve links de senha no log)");
        }
        if (!props.seguranca().cookieSeguro()) {
            erros.add("sabores.seguranca.cookie-seguro precisa ser true (cookies só por HTTPS)");
        }
        if (props.cors().origensPermitidas().stream().anyMatch(o -> !o.startsWith("https://"))) {
            erros.add("sabores.cors.origens-permitidas aceita só endereços https://");
        }
        if (!props.app().urlFront().startsWith("https://")) {
            erros.add("sabores.app.url-front precisa ser https://");
        }
        if (props.armazenamento().criarBucketSeFaltar()) {
            erros.add("sabores.armazenamento.criar-bucket-se-faltar é só para o MinIO local");
        }
        if (swagger) {
            erros.add("springdoc.api-docs.enabled expõe o mapa da API; deixe false em produção");
        }
        if (!erros.isEmpty()) {
            throw new IllegalStateException("Configuração insegura para produção:\n - " + String.join("\n - ", erros));
        }
    }
}
