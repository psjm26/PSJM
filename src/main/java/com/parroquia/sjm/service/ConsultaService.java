package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Servicio genérico de LECTURA para Supabase.
 * Centraliza GET a las tablas de agenda y sacramentos.
 */
@Service
public class ConsultaService {

    private final WebClient supabaseWebClient;
    private static final Logger log = LoggerFactory.getLogger(ConsultaService.class);

    /** Claves de query param que NO deben tratarse como filtros de columna */
    private static final Set<String> CLAVES_RESERVADAS = Set.of("tabla", "limit", "offset", "order");

    /** Prefijos de operador de Supabase (evita duplicar "eq.eq.UUID") */
    private static final String[] PREFIJOS = {"eq.", "ilike.", "gte.", "lte.", "neq.", "in.", "like.", "gt.", "lt."};

    public ConsultaService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    /**
     * Consulta registros de una tabla con filtros opcionales.
     * Los filtros llegan como Map<String,String> (nombre_columna -> valor).
     * Las claves reservadas (tabla, limit, offset, order) se ignoran como filtros.
     */
    public Mono<List<Map<String, Object>>> consultar(String tabla, Map<String, String> filtros,
                                                     Integer limit, Integer offset, String order) {
        return supabaseWebClient.get()
                .uri(uriBuilder -> {
                    UriBuilder ub = uriBuilder.path("/rest/v1/" + tabla);
                    Map<String, String> filtrosLimpios = limpiarFiltros(filtros);
                    if (filtrosLimpios != null) {
                        filtrosLimpios.forEach((col, val) -> {
                            if (val == null || val.isBlank()) return;
                            // Si el valor YA trae operador (eq., ilike., etc.) no se duplica
                            ub.queryParam(col, normalizarFiltro(val));
                        });
                    }
                    if (limit != null) ub.queryParam("limit", limit);
                    if (offset != null) ub.queryParam("offset", offset);
                    if (order != null && !order.isBlank()) ub.queryParam("order", order);
                    return ub.build();
                })
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.error("Error de Supabase al consultar {}: {}", tabla, errorBody);
                                    return Mono.error(new RuntimeException("Error al consultar en Supabase"));
                                })
                )
                .bodyToFlux(Map.class)
                .collectList()
                .map(lista -> {
                    if (lista == null) return Collections.<Map<String, Object>>emptyList();
                    return lista.stream()
                            .map(m -> new LinkedHashMap<>((Map<String, Object>) m))
                            .collect(Collectors.toList());
                });
    }

    /**
     * Consulta el conteo total de registros (para paginación).
     *
     * Supabase devuelve el total en DOS lugares:
     *   1. El header "Content-Range": N
     *   2. El cuerpo para select=count:  [{"count": N}]
     *
     * Usa el header Content-Range como fuente primaria; si no llega o no es
     * parseable (p.ej. lo elimina un proxy intermedio en Render/Koyeb, o el
     * cliente web), hace FALLBACK leyendo "count" del cuerpo de la respuesta.
     */
    public Mono<Long> contar(String tabla, Map<String, String> filtros) {
        return supabaseWebClient.get()
                .uri(uriBuilder -> {
                    UriBuilder ub = uriBuilder.path("/rest/v1/" + tabla)
                            .queryParam("limit", "0")
                            .queryParam("select", "count");
                    Map<String, String> filtrosLimpios = limpiarFiltros(filtros);
                    if (filtrosLimpios != null) {
                        filtrosLimpios.forEach((col, val) -> {
                            if (val == null || val.isBlank()) return;
                            ub.queryParam(col, normalizarFiltro(val));
                        });
                    }
                    return ub.build();
                })
                .header("Prefer", "count=exact")
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.error("Error de Supabase al contar {}: {}", tabla, errorBody);
                                    return Mono.error(new RuntimeException("Error al contar en Supabase"));
                                })
                )
                .toEntity(Map[].class)
                .map(resp -> {
                    // 1) Fuente primaria: header Content-Range  (*/N)
                    String cr = resp.getHeaders().getFirst("Content-Range");
                    if (cr != null) {
                        int slash = cr.lastIndexOf('/');
                        if (slash >= 0) {
                            try { return Long.parseLong(cr.substring(slash + 1).trim()); }
                            catch (NumberFormatException e) { /* seguir con fallback del body */ }
                        }
                    }
                    // 2) Fallback: leer "count" del cuerpo  [{"count": N}]
                    Long desdeBody = leerCountDelBody(resp.getBody());
                    if (desdeBody != null) return desdeBody;
                    return 0L;
                });
    }

    /** Extrae el total de "count" de un cuerpo Supabase [{"count": N}], o null si no está disponible. */
    private Long leerCountDelBody(Map[] body) {
        if (body == null || body.length == 0) return null;
        Object c = body[0].get("count");
        if (c instanceof Number) return ((Number) c).longValue();
        if (c instanceof String) {
            try { return Long.parseLong(((String) c).trim()); }
            catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    /** Elimina las claves reservadas (tabla, limit, offset, order) del map de filtros */
    private Map<String, String> limpiarFiltros(Map<String, String> filtros) {
        if (filtros == null) return null;
        Map<String, String> limpio = new java.util.HashMap<>(filtros);
        CLAVES_RESERVADAS.forEach(limpio::remove);
        return limpio;
    }

    /**
     * Si el valor ya incluye un operador de Supabase (eq., ilike., gte., lte., neq., in.)
     * se usa tal cual; de lo contrario se agrega el prefijo adecuado.
     */
    private String normalizarFiltro(String val) {
        String v = val.trim();
        for (String p : PREFIJOS) {
            if (v.startsWith(p)) return v;
        }
        if (v.contains("%")) return "ilike." + v;
        return "eq." + v;
    }
}