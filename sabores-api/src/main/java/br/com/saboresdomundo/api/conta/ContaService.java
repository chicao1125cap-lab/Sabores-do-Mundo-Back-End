package br.com.saboresdomundo.api.conta;

import br.com.saboresdomundo.api.auth.AuthDtos.UsuarioPublico;
import br.com.saboresdomundo.api.auth.TokenService;
import br.com.saboresdomundo.api.comum.ApiException;
import br.com.saboresdomundo.api.dados.SincronizacaoService;
import br.com.saboresdomundo.api.email.OutboxService;
import br.com.saboresdomundo.api.fotos.FotoService;
import br.com.saboresdomundo.api.premium.AssinaturaService;
import br.com.saboresdomundo.api.seguranca.Cripto;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Conta: dados públicos do usuário, exportação (LGPD) e exclusão por anonimização. */
@Service
public class ContaService {

    private final UsuarioRepository usuarios;
    private final ConsentimentoRepository consentimentos;
    private final Cripto cripto;
    private final TokenService tokens;
    private final SincronizacaoService dados;
    private final FotoService fotos;
    private final AssinaturaService assinaturas;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;

    public ContaService(UsuarioRepository usuarios, ConsentimentoRepository consentimentos, Cripto cripto,
                        TokenService tokens, SincronizacaoService dados, FotoService fotos,
                        AssinaturaService assinaturas, OutboxService outbox, JdbcTemplate jdbc) {
        this.usuarios = usuarios;
        this.consentimentos = consentimentos;
        this.cripto = cripto;
        this.tokens = tokens;
        this.dados = dados;
        this.fotos = fotos;
        this.assinaturas = assinaturas;
        this.outbox = outbox;
        this.jdbc = jdbc;
    }

    public UsuarioPublico publico(Usuario u) {
        return new UsuarioPublico(u.getId(), cripto.decifrar(u.getNomeCifrado()), cripto.decifrar(u.getEmailCifrado()),
                u.getCriadoEm(), u.getEmailConfirmadoEm() != null);
    }

    @Transactional(readOnly = true)
    public UsuarioPublico publico(UUID id) {
        return usuarios.findById(id).filter(Usuario::ativo).map(this::publico).orElseThrow(ApiException::naoEncontrado);
    }

    /**
     * Exclusão (LGPD). Apaga favoritos, listas, anotações e fotos; derruba as sessões; anonimiza a conta.
     * Ficam, sem nome nem e-mail: pagamentos (exigência fiscal) e os registros de consentimento.
     */
    @Transactional
    public void excluir(Usuario u) {
        String email = cripto.decifrar(u.getEmailCifrado());
        dados.apagarTudo(u.getId());
        fotos.marcarTodasParaApagar(u.getId());
        assinaturas.encerrarPorExclusao(u.getId());
        tokens.encerrarTodas(u.getId());
        jdbc.update("DELETE FROM link_email WHERE usuario_id = ?", u.getId());
        u.anonimizar(cripto.cifrar("Conta excluída"), cripto.cifrar("excluida-" + u.getId() + "@invalido"));
        outbox.enfileirar(email, OutboxService.Modelo.CONTA_EXCLUIDA, u.getIdioma(), Map.of());
    }

    /** "Baixar uma cópia dos meus dados": tudo o que é da pessoa, num JSON só. */
    @Transactional(readOnly = true)
    public Map<String, Object> exportar(UUID usuarioId) {
        Usuario u = usuarios.findById(usuarioId).filter(Usuario::ativo).orElseThrow(ApiException::naoEncontrado);
        Map<String, Object> tudo = new LinkedHashMap<>();
        tudo.put("geradoEm", Instant.now());
        tudo.put("conta", publico(u));
        tudo.put("idioma", u.getIdioma());
        tudo.put("consentimentos", consentimentos.findByUsuarioIdOrderByAceitoEmDesc(usuarioId).stream()
                .map(c -> Map.of("documento", c.getDocumento().name(), "versao", c.getVersaoDocumento(),
                        "aceitoEm", c.getAceitoEm()))
                .toList());
        tudo.put("assinaturas", assinaturas.historico(usuarioId));
        tudo.put("dados", dados.exportar(usuarioId));
        List<Map<String, Object>> listaFotos = fotos.listar(usuarioId);
        tudo.put("fotos", listaFotos);
        return tudo;
    }
}
