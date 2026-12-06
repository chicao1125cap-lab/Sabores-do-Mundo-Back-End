package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.auth.AuthDtos.RespostaUsuario;
import br.com.saboresdomundo.api.conta.ContaService;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rotas de conta no formato que o front do artifact já chama (modo remoto, VITE_AUTH_API_URL):
 * /auth/login, /auth/register, /auth/me, /auth/logout, /auth/password-reset, /auth/delete-account.
 * Controller só traduz HTTP; as regras ficam no AuthService.
 */
@RestController
@RequestMapping("/auth")
class AuthController {

    private final AuthService auth;
    private final ContaService contas;

    AuthController(AuthService auth, ContaService contas) {
        this.auth = auth;
        this.contas = contas;
    }

    @PostMapping("/register")
    RespostaUsuario cadastrar(@Valid @RequestBody AuthDtos.Cadastro corpo, HttpServletResponse res) {
        return new RespostaUsuario(auth.cadastrar(corpo, res));
    }

    @PostMapping("/login")
    RespostaUsuario entrar(@Valid @RequestBody AuthDtos.Login corpo, HttpServletResponse res) {
        return new RespostaUsuario(auth.entrar(corpo, res));
    }

    /** Sem sessão válida, o Spring Security responde 401 antes de chegar aqui; o front trata como "deslogado". */
    @GetMapping("/me")
    RespostaUsuario eu(@AuthenticationPrincipal UsuarioAutenticado eu) {
        return new RespostaUsuario(contas.publico(eu.id()));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> sair(HttpServletRequest req, HttpServletResponse res) {
        auth.sair(CookiesDeSessao.ler(req, CookiesDeSessao.RENOVACAO), res);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password-reset")
    ResponseEntity<Void> pedirNovaSenha(@Valid @RequestBody AuthDtos.PedidoNovaSenha corpo) {
        auth.pedirNovaSenha(corpo.email());
        return ResponseEntity.noContent().build();
    }

    /** Rota nova (o front ainda não tem a tela): recebe o token do e-mail e a senha nova. */
    @PostMapping("/password-reset/confirm")
    ResponseEntity<Void> definirNovaSenha(@Valid @RequestBody AuthDtos.NovaSenha corpo) {
        auth.definirNovaSenha(corpo);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/confirm-email")
    ResponseEntity<Void> confirmarEmail(@Valid @RequestBody AuthDtos.ConfirmarEmail corpo) {
        auth.confirmarEmail(corpo.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/delete-account")
    ResponseEntity<Void> excluir(@AuthenticationPrincipal UsuarioAutenticado eu,
                                 @Valid @RequestBody AuthDtos.ExcluirConta corpo, HttpServletResponse res) {
        auth.excluirConta(eu.id(), corpo.password(), res);
        return ResponseEntity.noContent().build();
    }
}
