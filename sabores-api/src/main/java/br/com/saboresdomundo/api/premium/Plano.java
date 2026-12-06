package br.com.saboresdomundo.api.premium;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Plano à venda. Os preços vêm da migração V2 (R$ 29,90/mês e R$ 239,90/ano). Só leitura na aplicação. */
@Entity
@Table(name = "plano")
public class Plano {

    @Id
    private String id;

    @Column(nullable = false, length = 10)
    private String periodo;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal preco;

    @Column(nullable = false, length = 3)
    private String moeda;

    @Column(nullable = false)
    private boolean ativo;

    protected Plano() {
    }

    public String getId() {
        return id;
    }

    public String getPeriodo() {
        return periodo;
    }

    public BigDecimal getPreco() {
        return preco;
    }

    public String getMoeda() {
        return moeda;
    }

    public boolean isAtivo() {
        return ativo;
    }

    public boolean anual() {
        return "ANUAL".equals(periodo);
    }
}
