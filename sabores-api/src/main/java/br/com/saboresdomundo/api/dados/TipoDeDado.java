package br.com.saboresdomundo.api.dados;

import br.com.saboresdomundo.api.premium.Recurso;
import java.util.regex.Pattern;

/**
 * Cada tipo de dado que o front guarda hoje no navegador (localStorage "sabores:userData:v1",
 * "sabores:nutri:*", "sabores:cozinha-segura:v1"), com as regras de cada um.
 *
 * | front (userData)        | tipo           | chave                    |
 * |-------------------------|----------------|--------------------------|
 * | favorites[]             | FAVORITO       | id da receita            |
 * | recent[]                | RECENTE        | id da receita            |
 * | notes{id: texto}        | ANOTACAO       | id da receita            |
 * | prepared{id: [...]}     | PREPARO        | id da receita            |
 * | cooking{id: {...}}      | COZINHANDO     | id da receita            |
 * | shopping[]              | ITEM_LISTA     | id do item               |
 * | plan[]                  | CARDAPIO       | id do item               |
 * | pantry[] (geladeira)    | GELADEIRA      | id do ingrediente        |
 * | cookedLog[] ("Eu fiz!") | FEITO          | id do registro           |
 * | myRecipes[]             | MINHA_RECEITA  | id da receita própria    |
 * | units, avoid, goals...  | PERFIL         | "perfil"                 |
 * | nutri:prefs             | NUTRI_PREFS    | "prefs"                  |
 * | nutri:pesos             | NUTRI_PESO     | data (AAAA-MM-DD)        |
 * | nutri:alimentos         | NUTRI_ALIMENTO | id do registro           |
 * | nutri:receitas          | NUTRI_RECEITA  | id do registro           |
 * | cozinha-segura          | COZINHA_SEGURA | "progresso"              |
 *
 * Ficam só no aparelho, de propósito: buscas recentes (privacidade) e cronômetros (não fazem sentido
 * em outro aparelho).
 */
public enum TipoDeDado {

    FAVORITO(Chave.SLUG, 256, 3000, null, false),
    RECENTE(Chave.SLUG, 256, 50, null, false),
    ANOTACAO(Chave.SLUG, 12_000, 3000, null, false),
    PREPARO(Chave.SLUG, 2048, 500, null, false),
    COZINHANDO(Chave.SLUG, 4096, 50, null, false),
    ITEM_LISTA(Chave.ID, 2048, 1000, null, false),          // vira Premium quando o item veio de uma receita
    CARDAPIO(Chave.ID, 1024, 1000, Recurso.CARDAPIO, false),
    GELADEIRA(Chave.SLUG, 256, 500, Recurso.GELADEIRA, false),
    FEITO(Chave.ID, 4096, 5000, null, false),
    MINHA_RECEITA(Chave.ID, 16_000, 500, null, false),
    PERFIL(Chave.FIXA, 4096, 1, null, false),
    NUTRI_PREFS(Chave.FIXA, 4096, 1, Recurso.NUTRICAO, true),
    NUTRI_PESO(Chave.DATA, 512, 3000, Recurso.NUTRICAO, true),
    NUTRI_ALIMENTO(Chave.ID, 2048, 10_000, Recurso.NUTRICAO, true),
    NUTRI_RECEITA(Chave.ID, 2048, 10_000, Recurso.NUTRICAO, true),
    COZINHA_SEGURA(Chave.FIXA, 4096, 1, Recurso.COZINHA_SEGURA, false);

    /** Formatos de chave aceitos. */
    enum Chave {
        SLUG("[a-z0-9][a-z0-9-]{0,119}"),       // ids do catálogo (br-feijoada, fam-arroz)
        ID("[A-Za-z0-9_-]{1,64}"),              // ids gerados pelo aparelho
        FIXA("[a-z]{1,20}"),                    // registro único por pessoa
        DATA("\\d{4}-\\d{2}-\\d{2}");           // um registro por dia

        final Pattern padrao;

        Chave(String regex) {
            this.padrao = Pattern.compile(regex);
        }
    }

    final Chave chave;
    /** Tamanho máximo do conteúdo em bytes (JSON). */
    final int bytesMax;
    /** Quantos itens ativos deste tipo uma pessoa pode ter (freio contra abuso, longe do uso normal). */
    final int itensMax;
    /** Recurso Premium exigido para gravar (null = grátis). */
    final Recurso recurso;
    /** Dado sensível (saúde: peso, diário alimentar): gravado cifrado. */
    final boolean sensivel;

    TipoDeDado(Chave chave, int bytesMax, int itensMax, Recurso recurso, boolean sensivel) {
        this.chave = chave;
        this.bytesMax = bytesMax;
        this.itensMax = itensMax;
        this.recurso = recurso;
        this.sensivel = sensivel;
    }

    boolean chaveValida(String valor) {
        return valor != null && chave.padrao.matcher(valor).matches();
    }
}
