package br.com.saboresdomundo.api.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/**
 * Formatos das rotas /auth. Os nomes dos campos (name, email, password) e a resposta {"user": {...}} são
 * EXATAMENTE os que o front do artifact já usa no modo remoto (VITE_AUTH_API_URL). Os limites repetem
 * as validações do front (nome com 2+ letras, senha de 8 a 128 caracteres).
 */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record Cadastro(
            @NotBlank @Size(min = 2, max = 120) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @Pattern(regexp = "pt|en") String idioma) {
    }

    public record Login(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {
    }

    public record PedidoNovaSenha(@NotBlank @Email @Size(max = 254) String email) {
    }

    public record NovaSenha(
            @NotBlank @Size(min = 20, max = 100) String token,
            @NotBlank @Size(min = 8, max = 128) String password) {
    }

    public record ConfirmarEmail(@NotBlank @Size(min = 20, max = 100) String token) {
    }

    public record ExcluirConta(@NotBlank @Size(max = 128) String password) {
    }

    /** O usuário como o front espera: id, name, email, createdAt. Nada além disso sai daqui. */
    public record UsuarioPublico(UUID id, String name, String email, Instant createdAt, boolean emailConfirmado) {
    }

    public record RespostaUsuario(UsuarioPublico user) {
    }
}
