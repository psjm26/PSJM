package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
public class PublicacionesParroquialesService {

    private static final Logger log = LoggerFactory.getLogger(PublicacionesParroquialesService.class);
    private static final ParameterizedTypeReference<List<Map<String, Object>>> ROWS_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient supabaseWebClient;

    public PublicacionesParroquialesService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    public Mono<List<Map<String, Object>>> consultarProclamas(LocalDate desde, LocalDate hasta) {
        validarRango(desde, hasta);
        return consultar("proclamas_matrimoniales", Map.of(
                "fecha_hasta", "gte." + desde,
                "fecha_desde", "lte." + hasta
        ), "fecha_desde.asc,created_at.asc");
    }

    public Mono<List<Map<String, Object>>> consultarAvisos(LocalDate desde, LocalDate hasta) {
        validarRango(desde, hasta);
        return consultar("avisos_parroquiales", Map.of(
                "and", "(fecha_aviso.gte." + desde + ",fecha_aviso.lte." + hasta + ")"
        ), "fecha_aviso.asc,created_at.asc");
    }

    public Mono<Map<String, Object>> crearProclama(Map<String, Object> datos) {
        String novio = texto(datos, "nombres_novio");
        String novia = texto(datos, "nombres_novia");
        LocalDate desde = fecha(datos, "fecha_desde");
        LocalDate hasta = fecha(datos, "fecha_hasta");
        validarProclama(novio, novia, desde, hasta);
        return insertar("proclamas_matrimoniales", Map.of(
                "nombres_novio", novio,
                "nombres_novia", novia,
                "fecha_desde", desde.toString(),
                "fecha_hasta", hasta.toString()
        ));
    }

    public Mono<Map<String, Object>> actualizarProclama(Long id, Map<String, Object> datos) {
        String novio = texto(datos, "nombres_novio");
        String novia = texto(datos, "nombres_novia");
        LocalDate desde = fecha(datos, "fecha_desde");
        LocalDate hasta = fecha(datos, "fecha_hasta");
        validarId(id);
        validarProclama(novio, novia, desde, hasta);
        return actualizar("proclamas_matrimoniales", id, Map.of(
                "nombres_novio", novio,
                "nombres_novia", novia,
                "fecha_desde", desde.toString(),
                "fecha_hasta", hasta.toString()
        ));
    }

    public Mono<Void> eliminarProclama(Long id) {
        return eliminar("proclamas_matrimoniales", id);
    }

    public Mono<Map<String, Object>> crearAviso(Map<String, Object> datos) {
        LocalDate fechaAviso = fecha(datos, "fecha_aviso");
        String descripcion = texto(datos, "descripcion");
        validarAviso(fechaAviso, descripcion);
        return insertar("avisos_parroquiales", Map.of(
                "fecha_aviso", fechaAviso.toString(),
                "descripcion", descripcion
        ));
    }

    public Mono<Map<String, Object>> actualizarAviso(Long id, Map<String, Object> datos) {
        LocalDate fechaAviso = fecha(datos, "fecha_aviso");
        String descripcion = texto(datos, "descripcion");
        validarId(id);
        validarAviso(fechaAviso, descripcion);
        return actualizar("avisos_parroquiales", id, Map.of(
                "fecha_aviso", fechaAviso.toString(),
                "descripcion", descripcion
        ));
    }

    public Mono<Void> eliminarAviso(Long id) {
        return eliminar("avisos_parroquiales", id);
    }

    private Mono<List<Map<String, Object>>> consultar(String tabla, Map<String, String> filtros, String orden) {
        return supabaseWebClient.get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path("/rest/v1/" + tabla).queryParam("select", "*");
                    filtros.forEach(builder::queryParam);
                    return builder.queryParam("order", orden).build();
                })
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(error -> errorSupabase("consultar", tabla, error)))
                .bodyToMono(ROWS_TYPE);
    }

    private Mono<Map<String, Object>> insertar(String tabla, Map<String, Object> datos) {
        return supabaseWebClient.post()
                .uri("/rest/v1/" + tabla)
                .header("Prefer", "return=representation")
                .bodyValue(datos)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(error -> errorSupabase("insertar", tabla, error)))
                .bodyToMono(ROWS_TYPE)
                .flatMap(this::primerRegistro);
    }

    private Mono<Map<String, Object>> actualizar(String tabla, Long id, Map<String, Object> datos) {
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/" + tabla)
                        .queryParam("id", "eq." + id)
                        .build())
                .header("Prefer", "return=representation")
                .bodyValue(datos)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(error -> errorSupabase("actualizar", tabla, error)))
                .bodyToMono(ROWS_TYPE)
                .defaultIfEmpty(List.of())
                .map(rows -> rows.isEmpty()
                        ? Map.<String, Object>of("id", id, "archived_local_only", true)
                        : rows.get(0));
    }

    private Mono<Void> eliminar(String tabla, Long id) {
        validarId(id);
        return supabaseWebClient.delete()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/" + tabla)
                        .queryParam("id", "eq." + id)
                        .build())
                .header("Prefer", "return=representation")
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .flatMap(error -> errorSupabase("eliminar", tabla, error)))
                .bodyToMono(ROWS_TYPE)
                .then();
    }

    private Mono<Map<String, Object>> primerRegistro(List<Map<String, Object>> filas) {
        return filas.isEmpty()
                ? Mono.error(new IllegalStateException("Supabase no devolvió el registro guardado."))
                : Mono.just(filas.get(0));
    }

    private Mono<? extends Throwable> errorSupabase(String operacion, String tabla, String detalle) {
        log.error("Error de Supabase al {} {}: {}", operacion, tabla, detalle);
        return Mono.error(new IllegalStateException("No se pudo " + operacion + " el registro en Supabase."));
    }

    private String texto(Map<String, Object> datos, String campo) {
        Object valor = datos.get(campo);
        return valor == null ? "" : valor.toString().trim();
    }

    private LocalDate fecha(Map<String, Object> datos, String campo) {
        Object valor = datos.get(campo);
        if (valor == null) {
            throw new IllegalArgumentException("El campo " + campo + " es obligatorio.");
        }
        return LocalDate.parse(valor.toString());
    }

    private void validarRango(LocalDate desde, LocalDate hasta) {
        if (desde == null || hasta == null || hasta.isBefore(desde)) {
            throw new IllegalArgumentException("El rango de fechas no es válido.");
        }
    }

    private void validarProclama(String novio, String novia, LocalDate desde, LocalDate hasta) {
        if (novio.isBlank() || novia.isBlank()) {
            throw new IllegalArgumentException("Ingrese los nombres completos de ambos contrayentes.");
        }
        validarRango(desde, hasta);
    }

    private void validarAviso(LocalDate fechaAviso, String descripcion) {
        if (fechaAviso == null || descripcion.isBlank()) {
            throw new IllegalArgumentException("La fecha y el contenido del aviso son obligatorios.");
        }
    }

    private void validarId(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("El ID del registro no es válido.");
        }
    }
}
