package br.com.saboresdomundo.api.premium;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlanoRepository extends JpaRepository<Plano, String> {

    List<Plano> findByAtivoTrueAndMoedaOrderByPrecoAsc(String moeda);
}
