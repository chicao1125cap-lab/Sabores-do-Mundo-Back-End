package br.com.saboresdomundo.api.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration
class EnviadoresConfig {

    private static final Logger LOG = LoggerFactory.getLogger(EnviadoresConfig.class);

    /** Produção: SMTP (o TLS é exigido na configuração do spring.mail). */
    @Bean
    @ConditionalOnProperty(name = "sabores.email.modo", havingValue = "smtp")
    EnviadorDeEmail enviadorSmtp(JavaMailSender mail, @Value("${sabores.email.remetente}") String remetente) {
        return (destino, modelo, idioma, dados) -> {
            ModelosDeEmail.Mensagem m = ModelosDeEmail.montar(modelo, idioma, dados);
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(remetente);
            msg.setTo(destino);
            msg.setSubject(m.assunto());
            msg.setText(m.corpo());
            mail.send(msg);
        };
    }

    /** Desenvolvimento: escreve no log em vez de enviar. Nunca ligar em produção (o link aparece no log). */
    @Bean
    @ConditionalOnProperty(name = "sabores.email.modo", havingValue = "log")
    EnviadorDeEmail enviadorLog() {
        return (destino, modelo, idioma, dados) -> {
            ModelosDeEmail.Mensagem m = ModelosDeEmail.montar(modelo, idioma, dados);
            LOG.info("[e-mail de desenvolvimento] {}\n{}", m.assunto(), m.corpo());
        };
    }
}
