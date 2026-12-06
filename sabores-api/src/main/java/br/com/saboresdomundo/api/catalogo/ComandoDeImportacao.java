package br.com.saboresdomundo.api.catalogo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Comando de importação. Uma rota de importação aberta na internet seria um alvo; um comando só roda quem
 * tem acesso ao servidor. Uso:
 *   java -jar sabores-api.jar --spring.profiles.active=prod,importar --catalogo=/caminho/para/catalogo
 * Importa, mostra o resumo e encerra (código de saída 0 = sucesso, 1 = erro e nada importado).
 */
@Component
@Profile("importar")
class ComandoDeImportacao implements ApplicationRunner {

    private final ImportadorDoCatalogo importador;
    private final ConfigurableApplicationContext contexto;

    ComandoDeImportacao(ImportadorDoCatalogo importador, ConfigurableApplicationContext contexto) {
        this.importador = importador;
        this.contexto = contexto;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> valores = args.getOptionValues("catalogo");
        Path pasta = Path.of(valores == null || valores.isEmpty() ? "catalogo" : valores.get(0));
        int codigo;
        if (!Files.isDirectory(pasta)) {
            System.err.println("Pasta do catálogo não encontrada: " + pasta.toAbsolutePath());
            codigo = 1;
        } else {
            try {
                ImportadorDoCatalogo.Resumo r = importador.importar(pasta);
                System.out.printf("Catálogo versão %d: %d receitas, %d ingredientes, %d países%s%n",
                        r.versao(), r.receitas(), r.ingredientes(), r.paises(),
                        r.jaImportado() ? " (já estava importado)" : "");
                codigo = 0;
            } catch (RuntimeException e) {
                System.err.println("Importação recusada: " + e.getMessage());
                codigo = 1;
            }
        }
        int fim = codigo;
        System.exit(SpringApplication.exit(contexto, () -> fim));
    }
}
