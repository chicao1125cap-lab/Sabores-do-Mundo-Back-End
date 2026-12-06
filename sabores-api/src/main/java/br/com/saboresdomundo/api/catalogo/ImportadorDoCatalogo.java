package br.com.saboresdomundo.api.catalogo;

import br.com.saboresdomundo.api.seguranca.Segredos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Importa a pasta catalogo/ (JSON no Git, a fonte da verdade) para o banco, numa transação só:
 * se UMA receita tiver erro, nada entra. Roda como comando (perfil "importar"), nunca como rota da API.
 *
 * Também gera o "pacote" de cada língua: o catálogo inteiro já traduzido, em JSON compactado (gzip),
 * que o app baixa uma vez por versão.
 */
@Service
public class ImportadorDoCatalogo {

    private static final Logger LOG = LoggerFactory.getLogger(ImportadorDoCatalogo.class);
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{0,79}");
    private static final Pattern PAIS = Pattern.compile("[A-Z]{2}");
    private static final Set<String> IDIOMAS_CONHECIDOS = Set.of("pt", "en");
    private static final Set<String> DIFICULDADES = Set.of("EASY", "MEDIUM", "HARD");
    /** Caminho da foto no bucket público de fotos do catálogo; o front junta com o endereço do servidor. */
    private static final Pattern FOTO = Pattern.compile("receitas/[a-z0-9][a-z0-9-]{0,79}\\.webp");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ImportadorDoCatalogo(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public record Resumo(int versao, int receitas, int ingredientes, int paises, boolean jaImportado) {
    }

    @Transactional
    public Resumo importar(Path pasta) {
        JsonNode versao = ler(pasta.resolve("versao.json"));
        int v = versao.path("versao").asInt(0);
        List<String> idiomas = new ArrayList<>();
        versao.path("idiomas").forEach(n -> idiomas.add(n.asText()));
        List<String> erros = new ArrayList<>();
        if (v <= 0) {
            erros.add("versao.json: 'versao' precisa ser um número maior que zero");
        }
        if (idiomas.isEmpty() || !IDIOMAS_CONHECIDOS.containsAll(idiomas)) {
            erros.add("versao.json: 'idiomas' precisa listar línguas conhecidas " + IDIOMAS_CONHECIDOS);
        }
        JsonNode paises = ler(pasta.resolve("paises.json"));
        JsonNode categorias = ler(pasta.resolve("categorias.json"));
        JsonNode ingredientes = ler(pasta.resolve("ingredientes.json"));
        List<JsonNode> arquivosDeReceitas = lerReceitas(pasta.resolve("receitas"));

        Set<String> codigosPaises = new HashSet<>();
        for (JsonNode p : paises) {
            String c = p.path("code").asText();
            if (!PAIS.matcher(c).matches()) {
                erros.add("paises.json: código inválido '" + c + "'");
            }
            if (p.path("continent").asText().isBlank()) {
                erros.add("paises.json: " + c + " sem continente");
            }
            exigirTraducao(p.path("name"), idiomas, "país " + c + ".name", erros);
            codigosPaises.add(c);
        }
        Set<String> idsCategorias = new HashSet<>();
        for (JsonNode c : categorias) {
            String id = c.path("id").asText();
            if (!SLUG.matcher(id).matches()) {
                erros.add("categorias.json: id inválido '" + id + "'");
            }
            exigirTraducao(c.path("name"), idiomas, "categoria " + id + ".name", erros);
            idsCategorias.add(id);
        }
        Set<String> idsIngredientes = new HashSet<>();
        for (JsonNode i : ingredientes) {
            String id = i.path("id").asText();
            if (!SLUG.matcher(id).matches()) {
                erros.add("ingredientes.json: id inválido '" + id + "'");
            }
            exigirTraducao(i.path("name"), idiomas, "ingrediente " + id + ".name", erros);
            idsIngredientes.add(id);
        }
        List<JsonNode> receitas = new ArrayList<>();
        Set<String> idsReceitas = new HashSet<>();
        for (JsonNode arquivo : arquivosDeReceitas) {
            String pais = arquivo.path("country").asText();
            if (!codigosPaises.contains(pais)) {
                erros.add("receitas: país desconhecido '" + pais + "'");
            }
            for (JsonNode r : arquivo.path("recipes")) {
                validarReceita(r, pais, idsCategorias, idsIngredientes, idiomas, erros);
                if (!idsReceitas.add(r.path("id").asText())) {
                    erros.add("receita repetida: " + r.path("id").asText());
                }
                receitas.add(((ObjectNode) r.deepCopy()).put("country", pais));
            }
        }
        verificarTraducoesEmTudo(paises, idiomas, "paises.json", erros);
        verificarTraducoesEmTudo(categorias, idiomas, "categorias.json", erros);
        verificarTraducoesEmTudo(ingredientes, idiomas, "ingredientes.json", erros);
        for (JsonNode r : receitas) {
            verificarTraducoesEmTudo(r, idiomas, "receita " + r.path("id").asText(), erros);
        }
        if (!erros.isEmpty()) {
            erros.forEach(e -> LOG.error("Catálogo: {}", e));
            throw new IllegalStateException("Catálogo com " + erros.size() + " erro(s); nada foi importado. "
                    + "Primeiro: " + erros.get(0));
        }

        // Pacotes primeiro: se esta versão já foi importada com OUTRO conteúdo, para aqui (suba a versão).
        boolean jaImportado = true;
        List<Object[]> pacotes = new ArrayList<>();
        for (String idioma : idiomas) {
            byte[] conteudo = montarPacote(v, idioma, idiomas, paises, categorias, ingredientes, receitas);
            byte[] gz = gzip(conteudo);
            // Hash do JSON, não do gzip: outra versão do compressor muda os bytes do gzip sem mudar o catálogo.
            String hash = Segredos.sha256(new String(conteudo, StandardCharsets.UTF_8));
            List<String> existente = jdbc.queryForList(
                    "SELECT hash FROM catalogo_pacote WHERE versao = ? AND idioma = ?", String.class, v, idioma);
            if (existente.isEmpty()) {
                jaImportado = false;
                long total = receitas.stream().filter(r -> !r.path("exclusivaAssinante").asBoolean(false)).count();
                pacotes.add(new Object[]{v, idioma, hash, gz, (int) total, Timestamp.from(Instant.now())});
            } else if (!existente.get(0).equals(hash)) {
                throw new IllegalStateException("A versão " + v + " já foi importada com outro conteúdo. "
                        + "Suba o número em versao.json.");
            }
        }
        if (jaImportado) {
            LOG.info("Catálogo versão {} já estava importado; nada mudou.", v);
            return new Resumo(v, receitas.size(), ingredientes.size(), paises.size(), true);
        }

        Timestamp agora = Timestamp.from(Instant.now());
        List<Object[]> traducoes = new ArrayList<>();
        jdbc.batchUpdate("""
                INSERT INTO pais (codigo, continente) VALUES (?, ?)
                ON CONFLICT (codigo) DO UPDATE SET continente = EXCLUDED.continente""",
                lista(paises, p -> new Object[]{p.path("code").asText(), p.path("continent").asText()}));
        paises.forEach(p -> traducoes(traducoes, "PAIS", p.path("code").asText(), p.path("name"), idiomas));
        jdbc.batchUpdate("""
                INSERT INTO categoria (id, ordem) VALUES (?, ?)
                ON CONFLICT (id) DO UPDATE SET ordem = EXCLUDED.ordem""",
                lista(categorias, c -> new Object[]{c.path("id").asText(), c.path("order").asInt(0)}));
        categorias.forEach(c -> traducoes(traducoes, "CATEGORIA", c.path("id").asText(), c.path("name"), idiomas));
        jdbc.batchUpdate("""
                INSERT INTO ingrediente (id, corredor) VALUES (?, ?)
                ON CONFLICT (id) DO UPDATE SET corredor = EXCLUDED.corredor""",
                lista(ingredientes, i -> new Object[]{i.path("id").asText(),
                        i.hasNonNull("aisle") ? i.get("aisle").asText() : null}));
        ingredientes.forEach(i -> traducoes(traducoes, "INGREDIENTE", i.path("id").asText(), i.path("name"), idiomas));

        List<Object[]> linhasReceitas = new ArrayList<>();
        List<Object[]> linhasIngredientes = new ArrayList<>();
        for (JsonNode r : receitas) {
            String id = r.path("id").asText();
            linhasReceitas.add(new Object[]{id, r.path("country").asText(), r.path("category").asText(),
                    r.path("servings").asInt(), r.path("prepMinutes").asInt(), r.path("cookMinutes").asInt(),
                    r.path("difficulty").asText(), r.path("popularity").asInt(0),
                    r.path("exclusivaAssinante").asBoolean(false),
                    r.hasNonNull("photo") ? r.get("photo").asText() : null, v, agora, agora});
            int ordem = 0;
            for (JsonNode x : r.path("ingredients")) {
                linhasIngredientes.add(new Object[]{id, ordem++, x.path("id").asText()});
            }
            traducoes(traducoes, "RECEITA", id, r.path("name"), idiomas);
        }
        jdbc.batchUpdate("""
                INSERT INTO receita (id, pais_codigo, categoria_id, porcoes, preparo_min, cozimento_min, dificuldade,
                                     popularidade, exclusiva_assinante, foto_chave, ativa, catalogo_versao,
                                     criado_em, atualizado_em)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET pais_codigo = EXCLUDED.pais_codigo,
                    categoria_id = EXCLUDED.categoria_id, porcoes = EXCLUDED.porcoes,
                    preparo_min = EXCLUDED.preparo_min, cozimento_min = EXCLUDED.cozimento_min,
                    dificuldade = EXCLUDED.dificuldade, popularidade = EXCLUDED.popularidade,
                    exclusiva_assinante = EXCLUDED.exclusiva_assinante, foto_chave = EXCLUDED.foto_chave, ativa = true,
                    catalogo_versao = EXCLUDED.catalogo_versao, atualizado_em = EXCLUDED.atualizado_em""",
                linhasReceitas);
        // Receita que saiu do JSON fica inativa, nunca apagada: há favoritos e cardápios apontando para ela.
        int inativas = jdbc.update("UPDATE receita SET ativa = false, atualizado_em = ? WHERE catalogo_versao <> ?",
                agora, v);
        jdbc.update("DELETE FROM receita_ingrediente WHERE receita_id IN (SELECT id FROM receita WHERE catalogo_versao = ?)", v);
        jdbc.batchUpdate("INSERT INTO receita_ingrediente (receita_id, ordem, ingrediente_id) VALUES (?, ?, ?)",
                linhasIngredientes);
        jdbc.batchUpdate("""
                INSERT INTO traducao (entidade, entidade_id, idioma, nome, busca_texto) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (entidade, entidade_id, idioma) DO UPDATE
                SET nome = EXCLUDED.nome, busca_texto = EXCLUDED.busca_texto""", traducoes);
        jdbc.batchUpdate("""
                INSERT INTO catalogo_pacote (versao, idioma, hash, conteudo_gz, total_receitas, gerado_em)
                VALUES (?, ?, ?, ?, ?, ?)""", pacotes);
        LOG.info("Catálogo versão {} importado: {} receitas ({} inativadas), {} ingredientes, {} países.",
                v, receitas.size(), inativas, ingredientes.size(), paises.size());
        return new Resumo(v, receitas.size(), ingredientes.size(), paises.size(), false);
    }

    private void validarReceita(JsonNode r, String pais, Set<String> categorias, Set<String> ingredientes,
                                List<String> idiomas, List<String> erros) {
        String id = r.path("id").asText();
        String onde = "receita " + id + " (" + pais + ")";
        if (!SLUG.matcher(id).matches()) {
            erros.add(onde + ": id inválido");
        }
        if (!categorias.contains(r.path("category").asText())) {
            erros.add(onde + ": categoria desconhecida '" + r.path("category").asText() + "'");
        }
        if (r.path("servings").asInt(0) <= 0) {
            erros.add(onde + ": porções precisam ser maiores que zero");
        }
        if (r.path("prepMinutes").asInt(-1) < 0 || r.path("cookMinutes").asInt(-1) < 0) {
            erros.add(onde + ": tempo inválido");
        }
        if (!DIFICULDADES.contains(r.path("difficulty").asText())) {
            erros.add(onde + ": dificuldade inválida");
        }
        exigirTraducao(r.path("name"), idiomas, onde + ".name", erros);
        exigirTraducao(r.path("description"), idiomas, onde + ".description", erros);
        if (!r.path("ingredients").isArray() || r.path("ingredients").isEmpty()) {
            erros.add(onde + ": sem ingredientes");
        }
        for (JsonNode x : r.path("ingredients")) {
            if (!ingredientes.contains(x.path("id").asText())) {
                erros.add(onde + ": ingrediente desconhecido '" + x.path("id").asText() + "'");
            }
            if (x.path("unit").asText().isBlank()) {
                erros.add(onde + ": ingrediente sem unidade '" + x.path("id").asText() + "'");
            }
            if (x.hasNonNull("qty") && x.get("qty").asDouble() <= 0) {
                erros.add(onde + ": quantidade inválida em '" + x.path("id").asText() + "'");
            }
        }
        if (!r.path("steps").isArray() || r.path("steps").isEmpty()) {
            erros.add(onde + ": sem passos");
        }
        if (!r.path("sources").isArray() || r.path("sources").isEmpty()) {
            erros.add(onde + ": sem fonte");
        }
        if (r.hasNonNull("photo")) {
            if (!FOTO.matcher(r.get("photo").asText()).matches()) {
                erros.add(onde + ": photo precisa ser 'receitas/<id>.webp' (caminho no bucket, não URL)");
            }
            exigirTraducao(r.path("photoCredit"), idiomas, onde + ".photoCredit", erros);
        }
    }

    private static void exigirTraducao(JsonNode n, List<String> idiomas, String onde, List<String> erros) {
        if (!n.isObject()) {
            erros.add(onde + ": precisa ser {\"pt\": ..., \"en\": ...}");
            return;
        }
        for (String idioma : idiomas) {
            if (!n.hasNonNull(idioma) || n.get(idioma).asText().isBlank()) {
                erros.add(onde + ": falta o texto em '" + idioma + "'");
            }
        }
    }

    /** Todo objeto de línguas ({"pt":..,"en":..}) em qualquer nível precisa ter todas as línguas da versão. */
    private void verificarTraducoesEmTudo(JsonNode n, List<String> idiomas, String onde, List<String> erros) {
        if (ehObjetoDeLinguas(n)) {
            exigirTraducao(n, idiomas, onde, erros);
            return;
        }
        if (n.isContainerNode()) {
            n.forEach(filho -> verificarTraducoesEmTudo(filho, idiomas, onde, erros));
        }
    }

    private static boolean ehObjetoDeLinguas(JsonNode n) {
        if (!n.isObject() || n.isEmpty()) {
            return false;
        }
        Iterator<String> chaves = n.fieldNames();
        while (chaves.hasNext()) {
            if (!IDIOMAS_CONHECIDOS.contains(chaves.next())) {
                return false;
            }
        }
        return true;
    }

    /** Troca cada {"pt":..,"en":..} pelo texto da língua pedida, em qualquer nível. */
    private JsonNode localizar(JsonNode n, String idioma) {
        if (ehObjetoDeLinguas(n)) {
            return n.get(idioma);
        }
        if (n.isObject()) {
            ObjectNode o = json.createObjectNode();
            n.fields().forEachRemaining(e -> o.set(e.getKey(), localizar(e.getValue(), idioma)));
            return o;
        }
        if (n.isArray()) {
            ArrayNode a = json.createArrayNode();
            n.forEach(x -> a.add(localizar(x, idioma)));
            return a;
        }
        return n;
    }

    private byte[] montarPacote(int versao, String idioma, List<String> idiomas, JsonNode paises, JsonNode categorias,
                                JsonNode ingredientes, List<JsonNode> receitas) {
        ObjectNode raiz = json.createObjectNode();
        raiz.put("versao", versao);
        raiz.put("idioma", idioma);
        raiz.set("idiomas", json.valueToTree(idiomas));
        raiz.set("paises", localizar(paises, idioma));
        raiz.set("categorias", localizar(categorias, idioma));
        raiz.set("ingredientes", localizar(ingredientes, idioma));
        ArrayNode lista = raiz.putArray("receitas");
        // Receitas exclusivas de assinante não vão no pacote público.
        receitas.stream().filter(r -> !r.path("exclusivaAssinante").asBoolean(false))
                .forEach(r -> lista.add(localizar(r, idioma)));
        try {
            return json.writeValueAsBytes(raiz);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void traducoes(List<Object[]> destino, String entidade, String id, JsonNode nomes,
                                  List<String> idiomas) {
        for (String idioma : idiomas) {
            String nome = nomes.path(idioma).asText();
            destino.add(new Object[]{entidade, id, idioma, nome.length() > 300 ? nome.substring(0, 300) : nome,
                    paraBusca(nome)});
        }
    }

    /** Minúsculas e sem acento: "Açaí" vira "acai". */
    static String paraBusca(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    private static byte[] gzip(byte[] dados) {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(saida)) {
            gz.write(dados);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return saida.toByteArray();
    }

    private JsonNode ler(Path arquivo) {
        try {
            return json.readTree(Files.readString(arquivo, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Não consegui ler " + arquivo.getFileName() + ": " + e.getMessage(), e);
        }
    }

    private List<JsonNode> lerReceitas(Path pasta) {
        try (Stream<Path> arquivos = Files.list(pasta)) {
            return arquivos.filter(p -> p.toString().endsWith(".json")).sorted().map(this::ler).toList();
        } catch (IOException e) {
            throw new IllegalStateException("Não consegui ler a pasta de receitas", e);
        }
    }

    private static List<Object[]> lista(JsonNode itens, java.util.function.Function<JsonNode, Object[]> f) {
        List<Object[]> l = new ArrayList<>();
        itens.forEach(i -> l.add(f.apply(i)));
        return l;
    }
}
