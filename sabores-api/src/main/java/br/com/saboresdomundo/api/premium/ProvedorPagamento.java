package br.com.saboresdomundo.api.premium;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Ponto de encaixe do provedor de pagamento (a escolha é do Chicão: Mercado Pago, Stripe...).
 * Para ligar um provedor real: uma classe nova que implementa esta interface, com o @Component dela.
 * O cartão nunca passa por este servidor: a pessoa paga na tela do provedor.
 */
public interface ProvedorPagamento {

    /** Nome curto, igual ao da rota do webhook: /webhooks/{nome}. */
    String nome();

    /**
     * Começa a compra. Devolve a URL da tela de pagamento do provedor, ou vazio quando a assinatura já
     * foi criada direto (caso do provedor de demonstração).
     */
    Optional<String> iniciarCompra(UUID usuarioId, Plano plano, UUID assinaturaId);

    /** Nome do cabeçalho HTTP em que o provedor manda a assinatura do aviso. */
    String cabecalhoDaAssinatura();

    /** Cancela a renovação no provedor (a pessoa usa até o fim do período pago). */
    void cancelarNoProvedor(String idExterno);

    /** Confere a assinatura criptográfica do aviso (webhook). Aviso sem assinatura válida é descartado. */
    boolean avisoAutentico(String corpo, String cabecalhoAssinatura, Instant agora);

    /** Traduz o aviso do provedor para o formato do Sabores. */
    Aviso lerAviso(String corpo);

    /** Um aviso já normalizado: qual evento, de qual assinatura, e a validade nova (se houver). */
    record Aviso(String eventoId, String tipo, String idExterno, Assinatura.Situacao novaSituacao, Instant validaAte) {
    }
}
