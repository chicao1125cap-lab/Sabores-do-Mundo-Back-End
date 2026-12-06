package br.com.saboresdomundo.api.auth;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface LinkEmailRepository extends JpaRepository<LinkEmail, UUID> {

    /** Trava a linha: o mesmo link clicado duas vezes ao mesmo tempo só vale uma. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LinkEmail l where l.hash = :hash")
    Optional<LinkEmail> buscarParaUsar(String hash);

    @Modifying
    @Query("delete from LinkEmail l where l.expiraEm < :limite")
    int apagarVencidosAntesDe(Instant limite);
}
