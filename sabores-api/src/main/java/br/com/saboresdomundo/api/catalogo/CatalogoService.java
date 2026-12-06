package br.com.saboresdomundo.api.catalogo;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Entrega o pacote do catálogo. O pacote (centenas de KB) fica em memória por até 1 minuto, para não ler
 * o mesmo bytea do banco a cada pedido; uma versão nova importada aparece em no máximo 1 minuto.
 */
@Service
public class CatalogoService {

    public record Pacote(int versao, String idioma, String hash, byte[] conteudoGz) {
    }

    private record EmCache(Pacote pacote, Instant ate) {
    }

    private static final Duration VIDA_DO_CACHE = Duration.ofMinutes(1);

    private final JdbcTemplate jdbc;
    private final Map<String, EmCache> cache = new ConcurrentHashMap<>();

    public CatalogoService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Integer> versaoAtual() {
        return Optional.ofNullable(jdbc.queryForObject("SELECT max(versao) FROM catalogo_pacote", Integer.class));
    }

    public List<String> idiomas() {
        return jdbc.queryForList("""
                SELECT idioma FROM catalogo_pacote
                WHERE versao = (SELECT max(versao) FROM catalogo_pacote) ORDER BY idioma""", String.class);
    }

    public Optional<Pacote> pacote(String idioma) {
        EmCache c = cache.get(idioma);
        if (c != null && Instant.now().isBefore(c.ate())) {
            return Optional.of(c.pacote());
        }
        List<Pacote> achados = jdbc.query("""
                SELECT versao, idioma, hash, conteudo_gz FROM catalogo_pacote
                WHERE idioma = ? ORDER BY versao DESC LIMIT 1""",
                (rs, i) -> new Pacote(rs.getInt("versao"), rs.getString("idioma"), rs.getString("hash"),
                        rs.getBytes("conteudo_gz")),
                idioma);
        if (achados.isEmpty()) {
            return Optional.empty();
        }
        cache.put(idioma, new EmCache(achados.get(0), Instant.now().plus(VIDA_DO_CACHE)));
        return Optional.of(achados.get(0));
    }
}
