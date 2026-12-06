package br.com.saboresdomundo.api.fotos;

import br.com.saboresdomundo.api.comum.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Fotos do "Eu fiz!". Privadas: cada uma só abre para a dona, por link temporário. */
@Service
public class FotoService {

    private static final Logger LOG = LoggerFactory.getLogger(FotoService.class);
    private static final int FOTOS_MAX = 500;

    private final JdbcTemplate jdbc;
    private final Armazenamento armazenamento;

    public FotoService(JdbcTemplate jdbc, Armazenamento armazenamento) {
        this.jdbc = jdbc;
        this.armazenamento = armazenamento;
    }

    /**
     * Valida e limpa a foto FORA da transação (é o passo lento), grava no bucket com uma chave gerada aqui
     * (nunca vinda do cliente) e só então registra no banco.
     */
    public Map<String, Object> enviar(UUID usuarioId, byte[] arquivo) {
        Integer total = jdbc.queryForObject(
                "SELECT count(*) FROM foto_usuario WHERE usuario_id = ? AND apagado_em IS NULL", Integer.class, usuarioId);
        if (total != null && total >= FOTOS_MAX) {
            throw ApiException.conflito("limite-de-fotos", "Você chegou ao limite de fotos. Apague algumas para enviar mais.");
        }
        ValidadorDeImagem.Imagem img = ValidadorDeImagem.limpar(arquivo);
        UUID id = UUID.randomUUID();
        String chave = "fotos/" + usuarioId + "/" + id + ".jpg";
        armazenamento.gravar(chave, img.jpeg(), "image/jpeg");
        try {
            jdbc.update("""
                    INSERT INTO foto_usuario (id, usuario_id, chave_objeto, tipo_conteudo, bytes, largura, altura, criado_em)
                    VALUES (?, ?, ?, 'image/jpeg', ?, ?, ?, ?)""",
                    id, usuarioId, chave, img.jpeg().length, img.largura(), img.altura(), Timestamp.from(Instant.now()));
        } catch (RuntimeException e) {
            armazenamento.apagar(chave);   // não deixa arquivo órfão no bucket
            throw e;
        }
        return Map.of("id", id, "largura", img.largura(), "altura", img.altura());
    }

    /** Link temporário. Foto de outra pessoa responde 404, como se não existisse. */
    public String link(UUID usuarioId, UUID fotoId) {
        List<String> chave = jdbc.queryForList(
                "SELECT chave_objeto FROM foto_usuario WHERE id = ? AND usuario_id = ? AND apagado_em IS NULL",
                String.class, fotoId, usuarioId);
        if (chave.isEmpty()) {
            throw ApiException.naoEncontrado();
        }
        return armazenamento.linkTemporario(chave.get(0));
    }

    @Transactional
    public void apagar(UUID usuarioId, UUID fotoId) {
        int n = jdbc.update("UPDATE foto_usuario SET apagado_em = now() WHERE id = ? AND usuario_id = ? AND apagado_em IS NULL",
                fotoId, usuarioId);
        if (n == 0) {
            throw ApiException.naoEncontrado();
        }
    }

    @Transactional
    public void marcarTodasParaApagar(UUID usuarioId) {
        jdbc.update("UPDATE foto_usuario SET apagado_em = now() WHERE usuario_id = ? AND apagado_em IS NULL", usuarioId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listar(UUID usuarioId) {
        return jdbc.queryForList("""
                SELECT id, largura, altura, criado_em AS "criadoEm" FROM foto_usuario
                WHERE usuario_id = ? AND apagado_em IS NULL ORDER BY criado_em""", usuarioId);
    }

    /** Tarefa: tira do bucket as fotos marcadas para apagar e depois remove o registro. */
    public int removerApagadas() {
        List<Map<String, Object>> lote = jdbc.queryForList(
                "SELECT id, chave_objeto FROM foto_usuario WHERE apagado_em IS NOT NULL ORDER BY apagado_em LIMIT 100");
        int removidas = 0;
        for (Map<String, Object> f : lote) {
            try {
                armazenamento.apagar((String) f.get("chave_objeto"));
                jdbc.update("DELETE FROM foto_usuario WHERE id = ?", f.get("id"));
                removidas++;
            } catch (RuntimeException e) {
                LOG.warn("Não consegui apagar a foto {} do bucket: {}", f.get("id"), e.getClass().getSimpleName());
            }
        }
        return removidas;
    }
}
