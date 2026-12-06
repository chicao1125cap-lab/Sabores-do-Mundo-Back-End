package br.com.saboresdomundo.api.conta;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    Optional<Usuario> findByEmailIndice(String emailIndice);

    boolean existsByEmailIndice(String emailIndice);

    /** Usado a cada pedido autenticado: confere se o token ainda vale (versão e conta ativa). */
    @Query("select u.versaoToken from Usuario u where u.id = :id and u.anonimizadoEm is null")
    Optional<Integer> versaoTokenSeAtivo(UUID id);
}
