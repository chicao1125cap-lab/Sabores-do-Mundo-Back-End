package br.com.saboresdomundo.api.config;

import br.com.saboresdomundo.api.auth.ConversorDeJwt;
import br.com.saboresdomundo.api.auth.CookiesDeSessao;
import br.com.saboresdomundo.api.auth.RenovacaoSilenciosaFilter;
import br.com.saboresdomundo.api.auth.TokenService;
import br.com.saboresdomundo.api.comum.Problemas;
import br.com.saboresdomundo.api.seguranca.CorpoMaximoFilter;
import br.com.saboresdomundo.api.seguranca.Limitador;
import br.com.saboresdomundo.api.seguranca.LimitadorFilter;
import br.com.saboresdomundo.api.seguranca.RotasPublicas;
import br.com.saboresdomundo.api.seguranca.SondagemFilter;
import br.com.saboresdomundo.api.seguranca.SpaCsrfTokenRequestHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Segurança da API, numa leitura só, na ordem em que um pedido passa:
 * CORS → freio por IP → tamanho do corpo → CSRF → renovação silenciosa → JWT do cookie → permissão → caça a ids.
 */
@Configuration
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain filtros(HttpSecurity http, SaboresProperties props, JwtDecoder decoder,
                                ConversorDeJwt conversor, TokenService tokens, CookiesDeSessao cookies,
                                Limitador limitador, ObjectMapper json,
                                @Value("${springdoc.api-docs.enabled:false}") boolean swagger) throws Exception {
        SaboresProperties.Seguranca seg = props.seguranca();
        RenovacaoSilenciosaFilter renovacao = new RenovacaoSilenciosaFilter(decoder, tokens, cookies);

        AuthenticationEntryPoint naoAutenticado = (req, res, e) -> Problemas.escrever(res, json,
                HttpStatus.UNAUTHORIZED, "nao-autenticado", "Entre na sua conta", "Sessão ausente ou vencida.", null);
        AccessDeniedHandler negado = (req, res, e) -> Problemas.escrever(res, json,
                HttpStatus.FORBIDDEN, "acesso-negado", "Acesso negado", "Pedido recusado.", null);

        // O cookie XSRF-TOKEN precisa ser legível pelo JavaScript do front (é assim que o padrão funciona).
        CookieCsrfTokenRepository csrf = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieCustomizer(c -> {
            c.secure(seg.cookieSeguro()).sameSite("Strict").path("/");
            if (seg.cookieDominio() != null && !seg.cookieDominio().isBlank()) {
                c.domain(seg.cookieDominio());
            }
        });

        http
                .cors(c -> c.configurationSource(cors(props.cors().origensPermitidas())))
                .csrf(c -> c.csrfTokenRepository(csrf)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                        // Webhooks e tarefas não usam cookie: são protegidos por assinatura HMAC e segredo.
                        .ignoringRequestMatchers("/webhooks/**", "/interno/**"))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(r -> r.disable())
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives(seg.csp()))
                        .frameOptions(f -> f.deny())
                        .httpStrictTransportSecurity(s -> s.includeSubDomains(true).maxAgeInSeconds(31_536_000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=(), usb=()")))
                .authorizeHttpRequests(a -> {
                    a.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    a.requestMatchers(RotasPublicas.TODAS).permitAll();
                    if (swagger) {
                        a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    a.anyRequest().authenticated();
                })
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(renovacao)
                        .jwt(j -> j.decoder(decoder).jwtAuthenticationConverter(conversor))
                        .authenticationEntryPoint(naoAutenticado)
                        .accessDeniedHandler(negado))
                .exceptionHandling(e -> e.authenticationEntryPoint(naoAutenticado).accessDeniedHandler(negado))
                .addFilterBefore(new LimitadorFilter(limitador, props.limites(), json), CsrfFilter.class)
                .addFilterAfter(new CorpoMaximoFilter(props.limites().corpoMaximoBytes(), json), LimitadorFilter.class)
                .addFilterBefore(renovacao, BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new SondagemFilter(limitador, props.limites().sondagensPorDezMinutos(), json),
                        AuthorizationFilter.class);
        return http.build();
    }

    /** Lista explícita de origens. "*" com cookies abriria a API para qualquer site: a aplicação recusa subir. */
    static CorsConfigurationSource cors(List<String> origens) {
        if (origens.stream().anyMatch(o -> o.contains("*"))) {
            throw new IllegalStateException("sabores.cors.origens-permitidas não aceita '*'. Liste os endereços do front.");
        }
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(origens);
        c.setAllowCredentials(true);
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        c.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "If-None-Match", "Accept-Language"));
        c.setExposedHeaders(List.of("ETag", "Retry-After"));
        c.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource fonte = new UrlBasedCorsConfigurationSource();
        fonte.registerCorsConfiguration("/**", c);
        return fonte;
    }
}
