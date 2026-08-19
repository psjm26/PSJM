package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * Servicio de limpieza de datos antiguos (>1 año).
 * Elimina registros de horario, misas_particulares y misas_comunitarias
 * con fecha/fecha_misa anterior a hace 1 año.
 */
@Service
public class DataCleanupService {

    private static final Logger log = LoggerFactory.getLogger(DataCleanupService.class);
    private final WebClient supabaseWebClient;

    public DataCleanupService(WebClient supabaseWebClient) {
        this.supabaseWebClient = supabaseWebClient;
    }

    /**
     * Ejecuta la limpieza de todos los datos antiguos (>1 año)
     * @return Mono con resumen de registros eliminados
     */
    public Mono<Map<String, Object>> ejecutarLimpieza() {
        LocalDate fechaLimite = LocalDate.now().minusYears(1);
        log.info("🧹 Iniciando limpieza de datos anteriores a: {}", fechaLimite);

        // Ejecutar las tres limpiezas en paralelo y combinar resultados
        return Mono.zip(
                limpiarHorarios(fechaLimite),
                limpiarMisasParticulares(fechaLimite),
                limpiarMisasComunitarias(fechaLimite)
        )
        .map(tuple -> {
            Map<String, Object> resultado = new HashMap<>();
            resultado.put("ok", true);
            resultado.put("message", "Limpieza completada");
            resultado.put("horarios_eliminados", tuple.getT1());
            resultado.put("misas_particulares_eliminadas", tuple.getT2());
            resultado.put("misas_comunitarias_eliminadas", tuple.getT3());
            resultado.put("fecha_limite", fechaLimite.toString());
            return resultado;
        })
        .onErrorResume(error -> {
            log.error("❌ Error durante la limpieza de datos: {}", error.getMessage(), error);
            Map<String, Object> errorMap = new HashMap<>();
            errorMap.put("ok", false);
            errorMap.put("error", error.getMessage());
            return Mono.just(errorMap);
        });
    }

    /**
     * Limpia registros de horarios con fecha de 1 año o más de antigüedad
     */
    private Mono<Long> limpiarHorarios(LocalDate fechaLimite) {
        String uri = String.format("/rest/v1/horario?fecha=lte.%s", fechaLimite.toString());

        return supabaseWebClient.delete()
                .uri(uri)
                .retrieve()
                .toBodilessEntity()
                .map(response -> {
                    // Supabase devuelve el count en headers si se solicita
                    String countHeader = response.getHeaders().getFirst("Content-Range");
                    long count = 0;
                    if (countHeader != null && countHeader.contains("/")) {
                        try {
                            count = Long.parseLong(countHeader.split("/")[1]);
                        } catch (Exception e) {
                            log.warn("No se pudo parsear el count de horarios eliminados: {}", countHeader);
                        }
                    }
                    log.info("✅ Horarios eliminados: {}", count);
                    return count;
                })
                .onErrorResume(error -> {
                    log.warn("⚠️ Error al limpiar horarios: {}", error.getMessage());
                    return Mono.just(0L);
                });
    }

    /**
     * Limpia registros de misas particulares con fecha_misa de 1 año o más de antigüedad
     */
    private Mono<Long> limpiarMisasParticulares(LocalDate fechaLimite) {
        String uri = String.format("/rest/v1/misas_particulares?fecha_misa=lte.%s", fechaLimite.toString());

        return supabaseWebClient.delete()
                .uri(uri)
                .retrieve()
                .toBodilessEntity()
                .map(response -> {
                    String countHeader = response.getHeaders().getFirst("Content-Range");
                    long count = 0;
                    if (countHeader != null && countHeader.contains("/")) {
                        try {
                            count = Long.parseLong(countHeader.split("/")[1]);
                        } catch (Exception e) {
                            log.warn("No se pudo parsear el count de misas particulares eliminadas: {}", countHeader);
                        }
                    }
                    log.info("✅ Misas particulares eliminadas: {}", count);
                    return count;
                })
                .onErrorResume(error -> {
                    log.warn("⚠️ Error al limpiar misas particulares: {}", error.getMessage());
                    return Mono.just(0L);
                });
    }

    /**
     * Limpia registros de misas comunitarias con fecha_misa de 1 año o más de antigüedad
     */
    private Mono<Long> limpiarMisasComunitarias(LocalDate fechaLimite) {
        String uri = String.format("/rest/v1/misas_comunitarias?fecha_misa=lte.%s", fechaLimite.toString());

        return supabaseWebClient.delete()
                .uri(uri)
                .retrieve()
                .toBodilessEntity()
                .map(response -> {
                    String countHeader = response.getHeaders().getFirst("Content-Range");
                    long count = 0;
                    if (countHeader != null && countHeader.contains("/")) {
                        try {
                            count = Long.parseLong(countHeader.split("/")[1]);
                        } catch (Exception e) {
                            log.warn("No se pudo parsear el count de misas comunitarias eliminadas: {}", countHeader);
                        }
                    }
                    log.info("✅ Misas comunitarias eliminadas: {}", count);
                    return count;
                })
                .onErrorResume(error -> {
                    log.warn("⚠️ Error al limpiar misas comunitarias: {}", error.getMessage());
                    return Mono.just(0L);
                });
    }
}
