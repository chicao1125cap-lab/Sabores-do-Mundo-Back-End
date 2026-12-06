package br.com.saboresdomundo.api.conta;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsentimentoRepository extends JpaRepository<Consentimento, UUID> {

    List<Consentimento> findByUsuarioIdOrderByAceitoEmDesc(UUID usuarioId);
}
