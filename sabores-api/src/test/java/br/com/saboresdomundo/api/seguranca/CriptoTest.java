package br.com.saboresdomundo.api.seguranca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Teste de unidade, sem Spring e sem banco. */
class CriptoTest {

    private final Cripto cripto = new Cripto("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void cifraEDecifraComEmojiEAcento() {
        String original = "Maria José 🍲 maria@exemplo.com";
        String cifrado = cripto.cifrar(original);
        assertThat(cifrado).startsWith("v1:").doesNotContain("Maria");
        assertThat(cripto.decifrar(cifrado)).isEqualTo(original);
    }

    @Test
    void mesmoTextoGeraCifrasDiferentes() {
        // IV novo a cada vez: quem lê o banco não descobre quem tem o mesmo nome.
        assertThat(cripto.cifrar("igual")).isNotEqualTo(cripto.cifrar("igual"));
    }

    @Test
    void textoAdulteradoEhRecusado() {
        String cifrado = cripto.cifrar("valor");
        char[] c = cifrado.toCharArray();
        int i = c.length - 3;
        c[i] = c[i] == 'A' ? 'B' : 'A';
        assertThatThrownBy(() -> cripto.decifrar(new String(c))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void chaveCurtaNaoSobe() {
        assertThatThrownBy(() -> new Cripto(new byte[16])).isInstanceOf(IllegalStateException.class);
    }
}
