package com.parroquia.sjm.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Filtro global de WebFlux que registra en consola TODOS los endpoints
 * que reciben peticiones HTTP:
 *   >> [MÉTODO] /ruta?query  → al recibir
 *   << [MÉTODO] /ruta -> status (ms)  → al responder
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter implements WebFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String method = request.getMethod().name();
        String path = request.getPath().value();
        String query = request.getQueryParams().toString();
        long inicio = System.currentTimeMillis();

        log.info(">> [{}] {}{}", method, path, query.isBlank() || "{}".equals(query) ? "" : "?" + query);

        ServerHttpResponse response = exchange.getResponse();
        return chain.filter(exchange).doFinally(signal -> {
            long duracion = System.currentTimeMillis() - inicio;
            int status = response.getStatusCode() != null ? response.getStatusCode().value() : 0;
            log.info("<< [{}] {} -> {} ({} ms)", method, path, status, duracion);
        });
    }
}