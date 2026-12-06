package br.com.saboresdomundo.api.catalogo;

import br.com.saboresdomundo.api.comum.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Catálogo público (o visitante também navega pelas receitas). */
@RestController
@RequestMapping("/publico/catalogo")
class CatalogoController {

    private final CatalogoService catalogo;

    CatalogoController(CatalogoService catalogo) {
        this.catalogo = catalogo;
    }

    @GetMapping("/versao")
    Map<String, Object> versao() {
        int v = catalogo.versaoAtual().orElseThrow(() -> ApiException.indisponivel("Catálogo ainda não importado."));
        return Map.of("versao", v, "idiomas", catalogo.idiomas());
    }

    /**
     * O catálogo inteiro de uma língua. O app guarda o pacote e manda o ETag em If-None-Match; se não mudou,
     * a resposta é 304 sem corpo. O conteúdo já está em gzip no banco: vai assim para quem aceita gzip.
     */
    @GetMapping("/pacote")
    ResponseEntity<byte[]> pacote(@RequestParam(defaultValue = "pt") String idioma,
                                  @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String seTiver,
                                  @RequestHeader(value = HttpHeaders.ACCEPT_ENCODING, required = false) String aceita) {
        if (!idioma.equals("pt") && !idioma.equals("en")) {
            throw ApiException.dadosInvalidos("Idioma inválido.");
        }
        CatalogoService.Pacote p = catalogo.pacote(idioma)
                .orElseThrow(() -> ApiException.indisponivel("Catálogo ainda não importado."));
        String etag = "\"" + p.hash() + "\"";
        CacheControl cache = CacheControl.noCache();   // o navegador guarda, mas sempre pergunta se mudou
        if (etag.equals(seTiver)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache).build();
        }
        boolean gzip = aceita != null && aceita.toLowerCase().contains("gzip");
        ResponseEntity.BodyBuilder r = ResponseEntity.ok().eTag(etag).cacheControl(cache)
                .contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
        if (gzip) {
            return r.header(HttpHeaders.CONTENT_ENCODING, "gzip").body(p.conteudoGz());
        }
        return r.body(descompactar(p.conteudoGz()));
    }

    private static byte[] descompactar(byte[] gz) {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
