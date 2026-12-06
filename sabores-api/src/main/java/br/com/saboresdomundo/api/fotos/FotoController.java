package br.com.saboresdomundo.api.fotos;

import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.seguranca.UsuarioAutenticado;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/app/fotos")
class FotoController {

    private final FotoService fotos;

    FotoController(FotoService fotos) {
        this.fotos = fotos;
    }

    @PostMapping
    ResponseEntity<Map<String, Object>> enviar(@AuthenticationPrincipal UsuarioAutenticado eu,
                                               @RequestParam("arquivo") MultipartFile arquivo) throws IOException {
        if (arquivo.getSize() > ValidadorDeImagem.BYTES_MAX) {
            throw ApiException.dadosInvalidos("A foto precisa ter até 5 MB.");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(fotos.enviar(eu.id(), arquivo.getBytes()));
    }

    /** Redireciona para um link temporário do bucket (a foto nunca é pública). */
    @GetMapping("/{id}")
    ResponseEntity<Void> ver(@AuthenticationPrincipal UsuarioAutenticado eu, @PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(fotos.link(eu.id(), id)))
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300").build();
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> apagar(@AuthenticationPrincipal UsuarioAutenticado eu, @PathVariable UUID id) {
        fotos.apagar(eu.id(), id);
        return ResponseEntity.noContent().build();
    }
}
