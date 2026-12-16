package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Locale;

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
                        convertirErrorSupabase(response, "insertar en " + tabla, "Error al guardar en Supabase"))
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
                        convertirErrorSupabase(response, "actualizar " + tabla + " id=" + id, "Error al actualizar en Supabase"))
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
                        convertirErrorSupabase(response, "eliminar " + tabla + " id=" + id, "Error al eliminar en Supabase"))
                .bodyToMono(Void.class)
                .thenReturn(Map.of("ok", true, "message", "Registro de " + tabla + " eliminado"));
    }

    private Mono<? extends Throwable> convertirErrorSupabase(
            ClientResponse response,
            String operacion,
            String mensajeGenerico
    ) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(errorBody -> {
                    log.error("Error de Supabase al {}: {}", operacion, errorBody);
                    if (esErrorDeAlmacenamiento(response.statusCode().value(), errorBody)) {
                        return new ResponseStatusException(
                                HttpStatus.INSUFFICIENT_STORAGE,
                                "SUPABASE_STORAGE_FULL"
                        );
                    }
                    return new RuntimeException(mensajeGenerico);
                });
    }

    private boolean esErrorDeAlmacenamiento(int status, String errorBody) {
        if (status == HttpStatus.INSUFFICIENT_STORAGE.value()) return true;

        String mensaje = errorBody.toLowerCase(Locale.ROOT);
        return mensaje.contains("53100")
                || mensaje.contains("no space left on device")
                || mensaje.contains("database is full")
                || mensaje.contains("database size limit")
                || mensaje.contains("quota exceeded")
                || mensaje.contains("storage limit")
                || mensaje.contains("disk full")
                || mensaje.contains("could not extend file");
    }
}