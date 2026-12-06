package br.com.saboresdomundo.api.seguranca;

import br.com.saboresdomundo.api.config.SaboresProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Índice cego: o e-mail fica cifrado (ninguém lê no banco), mas o login precisa achar a conta pelo e-mail.
 * A solução é gravar ao lado um HMAC-SHA256 do e-mail normalizado. O mesmo e-mail sempre dá o mesmo
 * índice, e sem a chave não dá para voltar do índice ao e-mail.
 */
@Component
public class IndiceCego {

    private final SecretKeySpec chave;

    @Autowired
    public IndiceCego(SaboresProperties props) {
        this(Base64.getDecoder().decode(props.seguranca().indiceCegoChave()));
    }

    public IndiceCego(byte[] chave) {
        if (chave.length < 32) {
            throw new IllegalStateException("A chave do índice cego precisa ter pelo menos 32 bytes em Base64.");
        }
        this.chave = new SecretKeySpec(chave, "HmacSHA256");
    }

    public static String normalizarEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    public String deEmail(String email) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(chave);
            return HexFormat.of().formatHex(mac.doFinal(normalizarEmail(email).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao calcular o índice", e);
        }
    }
}
