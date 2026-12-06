package br.com.saboresdomundo.api.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface TokenRenovacaoRepository extends JpaRepository<TokenRenovacao, UUID> {

    /** Trava a linha: duas renovações com o mesmo token passam uma de cada vez. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TokenRenovacao t where t.hash = :hash")
    Optional<TokenRenovacao> buscarParaRenovar(String hash);

    @Modifying
    @Query("update TokenRenovacao t set t.revogadoEm = :agora where t.familiaId = :familia and t.revogadoEm is null")
    int revogarFamilia(UUID familia, Instant agora);

    @Modifying
    @Query("update TokenRenovacao t set t.revogadoEm = :agora where t.usuarioId = :usuario and t.revogadoEm is null")
    int revogarTodosDoUsuario(UUID usuario, Instant agora);

    @Modifying
    @Query("delete from TokenRenovacao t where t.expiraEm < :limite")
    int apagarVencidosAntesDe(Instant limite);
}
