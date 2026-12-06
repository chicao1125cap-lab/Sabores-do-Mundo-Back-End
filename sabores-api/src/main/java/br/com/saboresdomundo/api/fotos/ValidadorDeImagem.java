package br.com.saboresdomundo.api.fotos;

import br.com.saboresdomundo.api.comum.ApiException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Confere e limpa uma foto enviada:
 * 1. olha os primeiros bytes (a "assinatura" do arquivo), não a extensão nem o Content-Type do pedido;
 * 2. lê só o cabeçalho para saber o tamanho em pixels, e recusa imagens gigantes antes de abrir
 *    (uma "bomba" de 50.000 x 50.000 pixels derrubaria a memória do servidor);
 * 3. redesenha a imagem e grava um JPEG novo: metadados como EXIF e GPS (o endereço de casa da pessoa)
 *    ficam para trás, e qualquer conteúdo escondido no arquivo original também.
 */
final class ValidadorDeImagem {

    static final long BYTES_MAX = 5L * 1024 * 1024;
    private static final long PIXELS_MAX = 40_000_000L;
    private static final int LADO_MAX = 1600;

    record Imagem(byte[] jpeg, int largura, int altura) {
    }

    private ValidadorDeImagem() {
    }

    static Imagem limpar(byte[] original) {
        if (original.length == 0 || original.length > BYTES_MAX) {
            throw ApiException.dadosInvalidos("A foto precisa ter até 5 MB.");
        }
        if (!jpeg(original) && !png(original)) {
            throw ApiException.dadosInvalidos("Envie uma foto em JPEG ou PNG.");
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(original))) {
            Iterator<ImageReader> leitores = ImageIO.getImageReaders(in);
            if (!leitores.hasNext()) {
                throw ApiException.dadosInvalidos("Arquivo de imagem inválido.");
            }
            ImageReader leitor = leitores.next();
            try {
                leitor.setInput(in, true, true);   // ignora metadados na leitura
                long pixels = (long) leitor.getWidth(0) * leitor.getHeight(0);
                if (pixels <= 0 || pixels > PIXELS_MAX) {
                    throw ApiException.dadosInvalidos("A foto tem pixels demais.");
                }
                BufferedImage lida = leitor.read(0);
                return regravar(lida);
            } finally {
                leitor.dispose();
            }
        } catch (IOException e) {
            throw ApiException.dadosInvalidos("Arquivo de imagem inválido.");
        }
    }

    private static Imagem regravar(BufferedImage lida) throws IOException {
        double escala = Math.min(1.0, (double) LADO_MAX / Math.max(lida.getWidth(), lida.getHeight()));
        int l = Math.max(1, (int) Math.round(lida.getWidth() * escala));
        int a = Math.max(1, (int) Math.round(lida.getHeight() * escala));
        BufferedImage nova = new BufferedImage(l, a, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = nova.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(lida, 0, 0, l, a, java.awt.Color.WHITE, null);
        } finally {
            g.dispose();
        }
        ImageWriter escritor = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(saida)) {
            escritor.setOutput(out);
            ImageWriteParam p = escritor.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.82f);
            escritor.write(null, new IIOImage(nova, null, null), p);
        } finally {
            escritor.dispose();
        }
        return new Imagem(saida.toByteArray(), l, a);
    }

    private static boolean jpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static boolean png(byte[] b) {
        return b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }
}
