package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Servicio genérico para escrituras de sacramentos (bautizo, confirmación, matrimonio).
 * Centraliza el acceso a Supabase para las tablas de sacramentos.
 */
@Service
public class SacramentoService {

    private final WebClient supabaseWebClient;
    private static final Logger log = LoggerFactory.getLogger(SacramentoService.class);

    public SacramentoService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    /**
     * Inserta un registro en la tabla indicada.
     * @param tabla nombre de la tabla Supabase (bautizos, confirmaciones, matrimonios)
     * @param body datos a insertar
     */
    public Mono<Map<String, Object>> insertar(String tabla, Map<String, Object> body) {
        return supabaseWebClient.post()
                .uri("/rest/v1/" + tabla)
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                    response.bodyToMono(String.class)
                            .flatMap(errorBody -> {
                                log.error("Error de Supabase al insertar en {}: {}", tabla, errorBody);
                                return Mono.error(new RuntimeException("Error al guardar en Supabase"));
                            })
                )
                .bodyToMono(Void.class)
                .thenReturn(Map.of("ok", true, "message", "Registro de " + tabla + " guardado"));
    }

    /**
     * Actualiza un registro por su ID propio.
     * @param tabla nombre de la tabla Supabase
     * @param id id propio del registro
     * @param body datos a actualizar
     */
    public Mono<Map<String, Object>> actualizar(String tabla, Long id, Map<String, Object> body) {
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/" + tabla)
                        .queryParam("id", "eq." + id)
                        .build())
                .bodyValue(body)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                    response.bodyToMono(String.class)
                            .flatMap(errorBody -> {
                                log.error("Error de Supabase al actualizar {} id={}: {}", tabla, id, errorBody);
                                return Mono.error(new RuntimeException("Error al actualizar en Supabase"));
                            })
                )
                .bodyToMono(Void.class)
                .thenReturn(Map.of("ok", true, "message", "Registro de " + tabla + " actualizado"));
    }

    public Mono<Map<String, Object>> eliminar(String tabla, Long id) {
        return supabaseWebClient.delete()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/" + tabla)
                        .queryParam("id", "eq." + id)
                        .build())
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                    response.bodyToMono(String.class)
                            .flatMap(errorBody -> {
                                log.error("Error de Supabase al eliminar {} id={}: {}", tabla, id, errorBody);
                                return Mono.error(new RuntimeException("Error al eliminar en Supabase"));
                            })
                )
                .bodyToMono(Void.class)
                .thenReturn(Map.of("ok", true, "message", "Registro de " + tabla + " eliminado"));
    }
}