package br.com.saboresdomundo.api.email;

import java.util.Map;

/** Textos dos e-mails, em português e inglês. Texto puro: sem HTML, sem imagens externas, sem rastreio. */
final class ModelosDeEmail {

    record Mensagem(String assunto, String corpo) {
    }

    private ModelosDeEmail() {
    }

    static Mensagem montar(OutboxService.Modelo modelo, String idioma, Map<String, String> d) {
        boolean en = "en".equals(idioma);
        String link = d.getOrDefault("link", "");
        return switch (modelo) {
            case CONFIRMAR_EMAIL -> en
                    ? new Mensagem("Confirm your email — Sabores do Mundo",
                    "Welcome to Sabores do Mundo!\n\nTo confirm your email, open this link (valid for 48 hours):\n"
                            + link + "\n\nIf you did not create an account, ignore this message.")
                    : new Mensagem("Confirme seu e-mail — Sabores do Mundo",
                    "Boas-vindas ao Sabores do Mundo!\n\nPara confirmar seu e-mail, abra este link (vale por 48 horas):\n"
                            + link + "\n\nSe você não criou uma conta, ignore esta mensagem.");
            case REDEFINIR_SENHA -> en
                    ? new Mensagem("Reset your password — Sabores do Mundo",
                    "We received a request to reset your password.\n\nOpen this link to choose a new one (valid for 1 hour):\n"
                            + link + "\n\nIf it was not you, ignore this message: your password stays the same.")
                    : new Mensagem("Redefina sua senha — Sabores do Mundo",
                    "Recebemos um pedido para redefinir sua senha.\n\nAbra este link para escolher outra (vale por 1 hora):\n"
                            + link + "\n\nSe não foi você, ignore esta mensagem: sua senha continua a mesma.");
            case CONTA_EXCLUIDA -> en
                    ? new Mensagem("Your account was deleted — Sabores do Mundo",
                    "Your Sabores do Mundo account and your personal data were deleted, as you asked.\n\n"
                            + "Payment records are kept without your name, as required by law.")
                    : new Mensagem("Sua conta foi excluída — Sabores do Mundo",
                    "Sua conta do Sabores do Mundo e seus dados pessoais foram excluídos, como você pediu.\n\n"
                            + "Os registros de pagamento ficam guardados sem o seu nome, como a lei exige.");
        };
    }
}
