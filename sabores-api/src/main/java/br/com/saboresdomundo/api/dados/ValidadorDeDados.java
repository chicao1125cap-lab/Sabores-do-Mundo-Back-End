package br.com.saboresdomundo.api.dados;

import br.com.saboresdomundo.api.premium.Recurso;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Confere o conteúdo de cada tipo antes de gravar. O servidor não confia no aparelho: formato, tamanho
 * e campos são checados aqui, mesmo que o front já valide. Devolve o motivo da recusa, ou null se está ok.
 */
final class ValidadorDeDados {

    private static final Pattern DATA = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{0,119}");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> CAMPOS_DO_PERFIL = Set.of(
            "units", "avoid", "goals", "onboarded", "cuisines", "diet", "household", "tema", "idioma");

    private ValidadorDeDados() {
    }

    static String validar(TipoDeDado tipo, JsonNode d) {
        if (d == null || !d.isObject()) {
            return "conteudo-deve-ser-objeto";
        }
        if (d.toString().getBytes(StandardCharsets.UTF_8).length > tipo.bytesMax) {
            return "conteudo-grande-demais";
        }
        return switch (tipo) {
            case RECENTE -> texto(d, "em", 40, false);
            case ANOTACAO -> texto(d, "texto", 5000, true);
            case PREPARO -> listaDeNumeros(d, "marcados", 300);
            case ITEM_LISTA -> itemDaLista(d);
            case CARDAPIO -> primeiro(slug(d, "recipeId", true), data(d, "date", true), texto(d, "meal", 20, false));
            case FEITO -> primeiro(slug(d, "recipeId", true), texto(d, "at", 40, true), texto(d, "note", 2000, false),
                    idOpcional(d, "photoId"));
            case MINHA_RECEITA -> texto(d, "name", 200, true);
            case PERFIL -> perfil(d);
            default -> null;   // FAVORITO, GELADEIRA, COZINHANDO, NUTRI_*, COZINHA_SEGURA: só o limite de tamanho
        };
    }

    /** Recurso Premium exigido por ESTE item (a lista de compras só é Premium quando veio de uma receita). */
    static Recurso recursoExigido(TipoDeDado tipo, JsonNode d) {
        if (tipo == TipoDeDado.ITEM_LISTA && d != null && d.path("recipes").isArray() && !d.path("recipes").isEmpty()) {
            return Recurso.LISTA_AUTOMATICA;
        }
        return tipo.recurso;
    }

    private static String itemDaLista(JsonNode d) {
        boolean temIngrediente = d.hasNonNull("ingredientId");
        return primeiro(
                texto(d, "name", 200, !temIngrediente),
                temIngrediente ? slug(d, "ingredientId", true) : null,
                texto(d, "unit", 20, false),
                texto(d, "aisle", 30, false),
                numeroOpcional(d, "quantity"),
                booleanoOpcional(d, "checked"),
                listaDeSlugs(d, "recipes", 50));
    }

    private static String perfil(JsonNode d) {
        Iterator<String> campos = d.fieldNames();
        while (campos.hasNext()) {
            String c = campos.next();
            if (!CAMPOS_DO_PERFIL.contains(c)) {
                return "campo-desconhecido";   // nada de campos extras (mass assignment)
            }
        }
        if (d.has("units") && !Set.of("metric", "br", "us").contains(d.get("units").asText())) {
            return "units-invalido";
        }
        if (d.has("tema") && !Set.of("light", "dark", "clean", "system").contains(d.get("tema").asText())) {
            return "tema-invalido";
        }
        if (d.has("idioma") && !Set.of("pt", "en").contains(d.get("idioma").asText())) {
            return "idioma-invalido";
        }
        if (d.hasNonNull("household") && (!d.get("household").isInt()
                || d.get("household").asInt() < 1 || d.get("household").asInt() > 6)) {
            return "household-invalido";
        }
        if (d.has("onboarded") && !d.get("onboarded").isBoolean()) {
            return "onboarded-invalido";
        }
        JsonNode avoid = d.path("avoid");
        return primeiro(
                listaDeSlugs(d, "goals", 30),
                listaDeSlugs(d, "cuisines", 300),
                listaDeSlugs(d, "diet", 20),
                avoid.isMissingNode() ? null : listaDeSlugs(avoid, "ingredients", 300),
                avoid.isMissingNode() ? null : listaDeTextos(avoid, "allergens", 30, 40));
    }

    private static String primeiro(String... motivos) {
        for (String m : motivos) {
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    private static String texto(JsonNode d, String campo, int max, boolean obrigatorio) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return obrigatorio ? campo + "-obrigatorio" : null;
        }
        if (!v.isTextual() || v.asText().length() > max || (obrigatorio && v.asText().isBlank())) {
            return campo + "-invalido";
        }
        return null;
    }

    private static String slug(JsonNode d, String campo, boolean obrigatorio) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return obrigatorio ? campo + "-obrigatorio" : null;
        }
        return v.isTextual() && SLUG.matcher(v.asText()).matches() ? null : campo + "-invalido";
    }

    private static String data(JsonNode d, String campo, boolean obrigatorio) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return obrigatorio ? campo + "-obrigatorio" : null;
        }
        return v.isTextual() && DATA.matcher(v.asText()).matches() ? null : campo + "-invalido";
    }

    private static String idOpcional(JsonNode d, String campo) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        return v.isTextual() && ID.matcher(v.asText()).matches() ? null : campo + "-invalido";
    }

    private static String numeroOpcional(JsonNode d, String campo) {
        JsonNode v = d.get(campo);
        return v == null || v.isNull() || (v.isNumber() && v.asDouble() >= 0 && v.asDouble() < 1_000_000)
                ? null : campo + "-invalido";
    }

    private static String booleanoOpcional(JsonNode d, String campo) {
        JsonNode v = d.get(campo);
        return v == null || v.isNull() || v.isBoolean() ? null : campo + "-invalido";
    }

    private static String listaDeNumeros(JsonNode d, String campo, int max) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isArray() || v.size() > max) {
            return campo + "-invalido";
        }
        for (JsonNode n : v) {
            if (!n.isInt()) {
                return campo + "-invalido";
            }
        }
        return null;
    }

    private static String listaDeSlugs(JsonNode d, String campo, int max) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isArray() || v.size() > max) {
            return campo + "-invalido";
        }
        for (JsonNode n : v) {
            if (!n.isTextual() || !SLUG.matcher(n.asText()).matches()) {
                return campo + "-invalido";
            }
        }
        return null;
    }

    private static String listaDeTextos(JsonNode d, String campo, int max, int tamanhoMax) {
        JsonNode v = d.get(campo);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isArray() || v.size() > max) {
            return campo + "-invalido";
        }
        for (JsonNode n : v) {
            if (!n.isTextual() || n.asText().length() > tamanhoMax) {
                return campo + "-invalido";
            }
        }
        return null;
    }
}
