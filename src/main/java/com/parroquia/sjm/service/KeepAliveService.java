package com.parroquia.sjm.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

@Service
public class KeepAliveService {

    private static final Logger log = LoggerFactory.getLogger(KeepAliveService.class);
    private final WebClient webClient;
    private final DataCleanupService dataCleanupService;

    // URL completa con el endpoint de salud
    @Value("${RENDER_EXTERNAL_URL:https://psjm-239s.onrender.com/api/v1/psjm/health}")
    private String selfUrl;

    public KeepAliveService(WebClient.Builder webClientBuilder, DataCleanupService dataCleanupService) {
        this.webClient = webClientBuilder.build();
        this.dataCleanupService = dataCleanupService;
    }

    @Scheduled(fixedRate = 150000) // 5 min
    public void keepAlive() {
        log.info("KeepAlive: Enviando ping de salud para evitar suspensión...");
        
        webClient.get()
                .uri(selfUrl)
                .retrieve()
                .bodyToMono(String.class)
                .subscribe(
                    success -> {
                        log.info("KeepAlive: Respuesta del servidor: {}", success);
                        // Ejecutar limpieza de datos después de confirmar que el servidor está OK
                        ejecutarLimpiezaProgramada();
                    },
                    error -> log.warn("KeepAlive: El servidor aún no responde (posible inicio en curso o 502): {}", error.getMessage())
                );
    }

    /**
     * Ejecuta la limpieza de datos antiguos de forma no bloqueante
     */
    private void ejecutarLimpiezaProgramada() {
        dataCleanupService.ejecutarLimpieza()
                .subscribe(
                    resultado -> {
                        if ((boolean) resultado.getOrDefault("ok", false)) {
                            log.info("✅ Limpieza de datos completada - Horarios: {}, Misas Particulares: {}, Misas Comunitarias: {}",
                                    resultado.get("horarios_eliminados"),
                                    resultado.get("misas_particulares_eliminadas"),
                                    resultado.get("misas_comunitarias_eliminadas"));
                        } else {
                            log.warn("⚠️ Error en la limpieza: {}", resultado.get("error"));
                        }
                    },
                    error -> log.error("❌ Error al ejecutar limpieza de datos: {}", error.getMessage())
                );
    }
}