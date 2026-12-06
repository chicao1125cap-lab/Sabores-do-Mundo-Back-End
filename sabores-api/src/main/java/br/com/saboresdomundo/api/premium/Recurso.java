package br.com.saboresdomundo.api.premium;

/**
 * Recursos do Sabores Premium, os mesmos da tela de planos do artifact (v40).
 * Grátis para sempre: receitas, busca, modo cozinha, favoritos, lista de compras manual, anotações e
 * receitas próprias.
 */
public enum Recurso {
    CARDAPIO,          // Cardápio da semana em minutos
    PASSAPORTE,        // Carimbe cada país que cozinhar
    DESAFIOS,          // Metas para cozinhar mais
    GELADEIRA,         // Receitas com o que tem em casa (Minha geladeira)
    COZINHA_SEGURA,    // Segurança dos alimentos
    NUTRICAO,          // Nutrientes de cada receita, diário e peso
    LISTA_AUTOMATICA   // Lista de compras que se monta sozinha (a partir da receita)
}
