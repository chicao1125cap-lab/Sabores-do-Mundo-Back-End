package br.com.saboresdomundo.api.seguranca;

import br.com.saboresdomundo.api.config.SaboresProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Cifra dados pessoais com AES-256-GCM. Cada valor leva um IV aleatório de 12 bytes, então o mesmo
 * e-mail cifrado duas vezes dá textos diferentes. O GCM também autentica: um texto adulterado no banco
 * falha ao decifrar, em vez de virar lixo silencioso.
 * Formato gravado: "v1:" + Base64(IV || texto cifrado || tag).
 */
@Component
public class Cripto {

    private static final String PREFIXO = "v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey chave;
    private final SecureRandom aleatorio = new SecureRandom();

    @Autowired
    public Cripto(SaboresProperties props) {
        this(Base64.getDecoder().decode(props.seguranca().criptoChave()));
    }

    public Cripto(byte[] chave) {
        if (chave.length != 32) {
            throw new IllegalStateException("A chave de criptografia precisa ter 32 bytes (256 bits) em Base64.");
        }
        this.chave = new SecretKeySpec(chave, "AES");
    }

    public String cifrar(String texto) {
        if (texto == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            aleatorio.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cifrado = c.doFinal(texto.getBytes(StandardCharsets.UTF_8));
            ByteBuffer b = ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado);
            return PREFIXO + Base64.getEncoder().encodeToString(b.array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao cifrar", e);
        }
    }

    public String decifrar(String gravado) {
        if (gravado == null) {
            return null;
        }
        if (!gravado.startsWith(PREFIXO)) {
            throw new IllegalStateException("Formato de dado cifrado desconhecido");
        }
        try {
            byte[] tudo = Base64.getDecoder().decode(gravado.substring(PREFIXO.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, tudo, 0, IV_BYTES));
            byte[] claro = c.doFinal(tudo, IV_BYTES, tudo.length - IV_BYTES);
            return new String(claro, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Falha ao decifrar (dado adulterado ou chave errada)", e);
        }
    }
}
