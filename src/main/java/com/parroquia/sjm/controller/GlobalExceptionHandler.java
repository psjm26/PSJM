package com.parroquia.sjm.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;

/**
 * Maneja errores globalmente y devuelve un JSON limpio y amigable
 * (sin código de excepción ni stacktrace) para que el frontend lo muestre
 * en el popup de error sin información técnica confusa.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Respuesta de error limpia y estructurada.
     */
    public record ApiError(
            String timestamp,
            int status,
            String error,
            String message,
            String path
    ) {}

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<ApiError>> handleBadRequest(IllegalArgumentException ex) {
        return Mono.just(ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError(
                        OffsetDateTime.now().toString(),
                        HttpStatus.BAD_REQUEST.value(),
                        "Bad Request",
                        mensajeLimpio(ex.getMessage()),
                        ""
                )));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public Mono<ResponseEntity<ApiError>> handleResponseStatus(ResponseStatusException ex) {
        HttpStatus status = (HttpStatus) ex.getStatusCode();
        return Mono.just(ResponseEntity.status(status)
                .body(new ApiError(
                        OffsetDateTime.now().toString(),
                        status.value(),
                        status.getReasonPhrase(),
                        mensajeLimpio(ex.getReason()),
                        ""
                )));
    }

    @ExceptionHandler(WebClientResponseException.class)
    public Mono<ResponseEntity<ApiError>> handleWebClient(WebClientResponseException ex) {
        HttpStatus status = (HttpStatus) ex.getStatusCode();
        // No loguear el stacktrace completo, solo un resumen amigable
        log.warn("Error de servicio externo: status={}, mensaje={}", status.value(), ex.getMessage());
        return Mono.just(ResponseEntity.status(status)
                .body(new ApiError(
                        OffsetDateTime.now().toString(),
                        status.value(),
                        status.getReasonPhrase(),
                        "El servicio externo (Supabase) devolvió un error. Intente nuevamente.",
                        ""
                )));
    }

    @ExceptionHandler(RuntimeException.class)
    public Mono<ResponseEntity<ApiError>> handleRuntime(RuntimeException ex) {
        // Solo mensaje corto en consola; NO se imprime el stacktrace completo
        log.error("Error interno de la aplicación: {}", ex.getMessage());
        return Mono.just(ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError(
                        OffsetDateTime.now().toString(),
                        HttpStatus.INTERNAL_SERVER_ERROR.value(),
                        "Internal Server Error",
                        "Ocurrió un error interno en el servidor. Intente nuevamente más tarde.",
                        ""
                )));
    }

    /** Elimina prefijos técnicos como "Error al guardar en Supabase: ..." o "400 BAD_REQUEST..." */
    private String mensajeLimpio(String mensaje) {
        if (mensaje == null || mensaje.isBlank()) return "Solicitud inválida o no se pudo procesar.";
        // Quitar los prefijos "400 BAD_REQUEST", "500 INTERNAL_SERVER_ERROR", etc.
        String limpio = mensaje.replaceAll("\\d{3}\\s+[A-Z_]+(\\s*:\\s*)?", "");
        // Limitar longitud razonable
        if (limpio.length() > 250) limpio = limpio.substring(0, 250) + "...";
        return limpio;
    }
}