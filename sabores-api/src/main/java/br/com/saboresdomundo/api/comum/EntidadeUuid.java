package br.com.saboresdomundo.api.comum;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * Base das entidades com id uuid gerado na aplicação (não no banco). Implementa Persistable para o
 * Spring Data saber que um objeto recém-criado é novo e fazer INSERT direto, sem um SELECT antes.
 */
@MappedSuperclass
public abstract class EntidadeUuid implements Persistable<UUID> {

    @Id
    private UUID id;

    @Transient
    private boolean nova = true;

    protected EntidadeUuid() {
    }

    protected EntidadeUuid(UUID id) {
        this.id = id;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return nova;
    }

    @PostLoad
    @PostPersist
    void marcarComoExistente() {
        this.nova = false;
    }
}
