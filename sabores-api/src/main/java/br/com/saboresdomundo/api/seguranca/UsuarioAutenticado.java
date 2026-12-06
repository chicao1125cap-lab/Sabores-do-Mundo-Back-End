package br.com.saboresdomundo.api.seguranca;

import java.util.UUID;

/** Quem está fazendo o pedido. Vem SEMPRE do token, nunca de um id enviado pelo front. */
public record UsuarioAutenticado(UUID id, String papel) {
}
