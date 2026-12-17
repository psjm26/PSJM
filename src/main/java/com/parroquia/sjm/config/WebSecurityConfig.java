package com.parroquia.sjm.config;

import com.parroquia.sjm.service.TokenService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.server.authentication.AuthenticationWebFilter;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.authentication.WebFilterChainServerAuthenticationSuccessHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.Locale;
import java.util.List;
import java.util.Set;

/**
 * Configuración de seguridad web reactiva
 */
@Configuration
@EnableWebFluxSecurity
public class WebSecurityConfig {

    private static final List<String> CARGOS_PERMITIDOS = List.of(
            "ROLE_PARROCO",
            "ROLE_ADMINISTRADOR_PARROQUIAL",
            "ROLE_ADMINISTRADOR",
            "ROLE_VICARIO",
            "ROLE_SACRISTAN",
            "ROLE_SECRETARIA"
    );

    private final TokenService tokenService;

    public WebSecurityConfig(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/v1/psjm/health",
            "/api/v1/psjm/usuarios/login",
            "/api/v1/psjm/usuarios/registrar",
            "/api/v1/psjm/usuarios/solicitar-recuperacion",
            "/api/v1/psjm/usuarios/restablecer-clave"
    );

    public static boolean isPublicPath(String path) {
        return PUBLIC_PATHS.contains(path) || "/**".equals(path);
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .authorizeExchange(authz -> authz
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers("/api/v1/psjm/health").permitAll()
                        .pathMatchers("/api/v1/psjm/usuarios/login").permitAll()
                        .pathMatchers("/api/v1/psjm/usuarios/registrar").permitAll()
                        .pathMatchers("/api/v1/psjm/usuarios/solicitar-recuperacion").permitAll()
                        .pathMatchers("/api/v1/psjm/usuarios/restablecer-clave").permitAll()
                        .pathMatchers("/api/v1/psjm/usuarios/sacerdotes").hasAuthority("ROLE_SECRETARIA")
                        .anyExchange().hasAnyAuthority(CARGOS_PERMITIDOS.toArray(String[]::new))
                )
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint((exchange, ex) ->
                        Mono.fromRunnable(() -> exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED)))
                )
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance());

        AuthenticationWebFilter jwtFilter = new AuthenticationWebFilter(authManager());
        jwtFilter.setServerAuthenticationConverter(jwtAuthenticationConverter(tokenService));
        jwtFilter.setRequiresAuthenticationMatcher(ServerWebExchangeMatchers.anyExchange());
        jwtFilter.setAuthenticationSuccessHandler(new WebFilterChainServerAuthenticationSuccessHandler());
        jwtFilter.setAuthenticationFailureHandler((exchange, exception) -> Mono.fromRunnable(() ->
            exchange.getExchange().getResponse().setStatusCode(HttpStatus.UNAUTHORIZED)));

        http.addFilterAt(jwtFilter, SecurityWebFiltersOrder.AUTHENTICATION);
        return http.build();
    }

    @Bean
    public ReactiveAuthenticationManager authManager() {
        return authentication -> {
            String token = (String) authentication.getCredentials();
            if (token == null || token.isBlank()) {
            return Mono.error(new AuthenticationException("Token inválido") {});
            }

            return Mono.justOrEmpty(tokenService.validarToken(token)
                .map(claims -> new UsernamePasswordAuthenticationToken(
                    claims.usuario(), token, List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(
                            authorityForCargo(claims.cargo())))))
                .orElse(null));
        };
    }

    @Bean
    public ServerAuthenticationConverter jwtAuthenticationConverter(TokenService tokenService) {
        return exchange -> {
            String authHeader = exchange.getRequest().getHeaders().getFirst("Authorization");
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                return Mono.empty();
            }

            String token = authHeader.substring(7);
            if (tokenService.validarToken(token).isEmpty()) {
                return Mono.empty();
            }

            return Mono.just(new UsernamePasswordAuthenticationToken(
                    token, token, java.util.Collections.emptyList()));
        };
    }

    private static String authorityForCargo(String cargo) {
        String normalized = cargo == null ? "" : cargo
            .transform(value -> java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD))
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT)
                .trim()
                .replaceAll("\\s+", "_");
        return "ROLE_" + normalized;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(Arrays.asList(
                "http://localhost:4200",
                "http://localhost:3000",
                "http://127.0.0.1:*",
                "https://localhost",
                "http://localhost",
                "capacitor://localhost",
                "https://*.onrender.com"
        ));
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(Arrays.asList("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
