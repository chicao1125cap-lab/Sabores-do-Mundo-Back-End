package br.com.saboresdomundo.api.auth;

import br.com.saboresdomundo.api.conta.UsuarioRepository;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Transforma o JWT (já com assinatura e validade conferidas) em quem está logado.
 * Confere também no banco se a conta segue ativa e se a versão do token é a atual: trocar a senha ou
 * excluir a conta derruba os tokens antigos na hora, sem esperar os 15 minutos.
 */
@Component
public class ConversorDeJwt implements Converter<Jwt, AbstractAuthenticationToken> {

    private final UsuarioRepository usuarios;

    public ConversorDeJwt(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID id;
        try {
            id = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidBearerTokenException("Token sem conta válida");
        }
        Object ver = jwt.getClaim("ver");
        Optional<Integer> atual = usuarios.versaoTokenSeAtivo(id);
        if (atual.isEmpty() || !(ver instanceof Number n) || n.intValue() != atual.get()) {
            throw new InvalidBearerTokenException("Sessão encerrada");
        }
        String papel = "ADMIN".equals(jwt.getClaimAsString("papel")) ? "ADMIN" : "USUARIO";
        UsuarioAutenticado eu = new UsuarioAutenticado(id, papel);
        return new UsernamePasswordAuthenticationToken(eu, null, List.of(new SimpleGrantedAuthority("ROLE_" + papel)));
    }
}
