package br.com.saboresdomundo.api.premium;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** As situações vão como parâmetro (e não escritas na consulta) para a consulta não depender do nome da classe. */
public interface AssinaturaRepository extends JpaRepository<Assinatura, UUID> {

    /** Situações que podem liberar o Premium (a cancelada vale até o fim do período pago). */
    List<Assinatura.Situacao> LIBERAM = List.of(Assinatura.Situacao.TESTE, Assinatura.Situacao.ATIVA,
            Assinatura.Situacao.CANCELADA);
    List<Assinatura.Situacao> EM_ANDAMENTO = List.of(Assinatura.Situacao.PENDENTE, Assinatura.Situacao.TESTE,
            Assinatura.Situacao.ATIVA);

    List<Assinatura> findByUsuarioIdOrderByCriadoEmDesc(UUID usuarioId);

    @Query("""
            select count(a) > 0 from Assinatura a
            where a.usuarioId = :usuarioId and a.validaAte > :agora and a.situacao in :situacoes""")
    boolean existeValida(UUID usuarioId, Instant agora, Collection<Assinatura.Situacao> situacoes);

    default boolean liberaPremium(UUID usuarioId, Instant agora) {
        return existeValida(usuarioId, agora, LIBERAM);
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Assinatura a where a.provedor = :provedor and a.idExterno = :idExterno")
    Optional<Assinatura> buscarParaAtualizar(String provedor, String idExterno);

    Optional<Assinatura> findFirstByUsuarioIdAndSituacaoIn(UUID usuarioId, Collection<Assinatura.Situacao> situacoes);

    default Optional<Assinatura> emAndamento(UUID usuarioId) {
        return findFirstByUsuarioIdAndSituacaoIn(usuarioId, EM_ANDAMENTO);
    }

    /** Fim do período: o que passou da validade vira EXPIRADA (a tarefa diária chama isto). */
    @Modifying
    @Query("""
            update Assinatura a set a.situacao = :expirada, a.atualizadoEm = :agora
            where a.validaAte < :agora and a.situacao in :situacoes""")
    int expirar(Instant agora, Assinatura.Situacao expirada, Collection<Assinatura.Situacao> situacoes);

    default int expirarVencidas(Instant agora) {
        return expirar(agora, Assinatura.Situacao.EXPIRADA, LIBERAM);
    }
}
