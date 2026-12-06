package br.com.saboresdomundo.api.seguranca;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Limite de requisições por "balde de fichas": cada chave (IP, conta) tem um balde com N fichas que se
 * recarrega aos poucos. Cada pedido gasta uma ficha; balde vazio = 429 até recarregar.
 *
 * shortcut: o estado fica na memória desta instância. Com 2 ou mais instâncias, cada uma conta separado
 * (o limite real vira N x instâncias). Ao escalar, trocar por Bucket4j com Redis.
 */
@Component
public class Limitador {

    private final Map<String, Balde> baldes = new ConcurrentHashMap<>();

    /** Tenta gastar uma ficha. Devolve 0 se pode seguir, ou quantos segundos esperar. */
    public long consumir(String chave, int capacidade, Duration janela) {
        Balde b = baldes.computeIfAbsent(chave, k -> new Balde(capacidade, janela));
        return b.consumir();
    }

    /** Só consulta, sem gastar (para checar a cota de sondagem antes de atender). */
    public boolean esgotado(String chave) {
        Balde b = baldes.get(chave);
        return b != null && b.vazio();
    }

    /** Libera a memória das chaves paradas há muito tempo. */
    @Scheduled(fixedDelay = 600_000)
    void limpar() {
        long agora = System.nanoTime();
        baldes.entrySet().removeIf(e -> e.getValue().paradoDesde(agora) > Duration.ofHours(1).toNanos());
    }

    private static final class Balde {
        private final int capacidade;
        private final double fichasPorNano;
        private double fichas;
        private long ultimo;

        Balde(int capacidade, Duration janela) {
            this.capacidade = capacidade;
            this.fichasPorNano = (double) capacidade / janela.toNanos();
            this.fichas = capacidade;
            this.ultimo = System.nanoTime();
        }

        synchronized long consumir() {
            recarregar();
            if (fichas >= 1) {
                fichas -= 1;
                return 0;
            }
            double faltaNanos = (1 - fichas) / fichasPorNano;
            return Math.max(1, (long) Math.ceil(faltaNanos / 1_000_000_000d));
        }

        synchronized boolean vazio() {
            recarregar();
            return fichas < 1;
        }

        synchronized long paradoDesde(long agora) {
            return agora - ultimo;
        }

        private void recarregar() {
            long agora = System.nanoTime();
            fichas = Math.min(capacidade, fichas + (agora - ultimo) * fichasPorNano);
            ultimo = agora;
        }
    }
}
