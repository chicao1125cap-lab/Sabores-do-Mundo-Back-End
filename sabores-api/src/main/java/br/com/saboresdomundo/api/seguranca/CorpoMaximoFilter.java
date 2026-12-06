package br.com.saboresdomundo.api.seguranca;

import br.com.saboresdomundo.api.comum.Problemas;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Recusa corpos JSON acima do limite (64 KB) ANTES de o Jackson ler. Sem isso, um pedido de 500 MB
 * ocuparia memória do servidor mesmo sendo recusado depois. O upload de fotos tem limite próprio
 * (spring.servlet.multipart) e fica de fora.
 */
public class CorpoMaximoFilter extends OncePerRequestFilter {

    private final long maximo;
    private final ObjectMapper json;

    public CorpoMaximoFilter(long maximo, ObjectMapper json) {
        this.maximo = maximo;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String ct = req.getContentType();
        return ct != null && ct.toLowerCase().startsWith("multipart/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        long declarado = req.getContentLengthLong();
        if (declarado > maximo) {
            Problemas.escrever(res, json, HttpStatus.PAYLOAD_TOO_LARGE, "corpo-grande", "Pedido grande demais",
                    "O corpo do pedido passa do tamanho máximo.", null);
            return;
        }
        // Corpo sem tamanho declarado (chunked): conta os bytes enquanto lê.
        chain.doFilter(declarado < 0 ? new Limitado(req, maximo) : req, res);
    }

    private static final class Limitado extends HttpServletRequestWrapper {
        private final long maximo;

        Limitado(HttpServletRequest req, long maximo) {
            super(req);
            this.maximo = maximo;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream original = super.getInputStream();
            return new ServletInputStream() {
                private long lidos;

                @Override
                public int read() throws IOException {
                    int b = original.read();
                    if (b >= 0 && ++lidos > maximo) {
                        throw new IOException("Corpo do pedido acima do limite");
                    }
                    return b;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    int n = original.read(buf, off, len);
                    if (n > 0 && (lidos += n) > maximo) {
                        throw new IOException("Corpo do pedido acima do limite");
                    }
                    return n;
                }

                @Override
                public boolean isFinished() {
                    return original.isFinished();
                }

                @Override
                public boolean isReady() {
                    return original.isReady();
                }

                @Override
                public void setReadListener(ReadListener l) {
                    original.setReadListener(l);
                }
            };
        }
    }
}
