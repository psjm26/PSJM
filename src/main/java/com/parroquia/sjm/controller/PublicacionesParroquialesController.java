package com.parroquia.sjm.controller;

import com.parroquia.sjm.service.PublicacionesParroquialesService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/psjm/publicaciones")
public class PublicacionesParroquialesController {

    private final PublicacionesParroquialesService publicacionesService;

    public PublicacionesParroquialesController(PublicacionesParroquialesService publicacionesService) {
        this.publicacionesService = publicacionesService;
    }

    @GetMapping("/proclamas")
    public Mono<List<Map<String, Object>>> consultarProclamas(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return publicacionesService.consultarProclamas(desde, hasta);
    }

    @PostMapping("/proclamas")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> crearProclama(@RequestBody Map<String, Object> datos) {
        return publicacionesService.crearProclama(datos);
    }

    @PatchMapping("/proclamas/{id}")
    public Mono<Map<String, Object>> actualizarProclama(
            @PathVariable Long id,
            @RequestBody Map<String, Object> datos) {
        return publicacionesService.actualizarProclama(id, datos);
    }

    @DeleteMapping("/proclamas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> eliminarProclama(@PathVariable Long id) {
        return publicacionesService.eliminarProclama(id);
    }

    @GetMapping("/avisos")
    public Mono<List<Map<String, Object>>> consultarAvisos(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return publicacionesService.consultarAvisos(desde, hasta);
    }

    @PostMapping("/avisos")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> crearAviso(@RequestBody Map<String, Object> datos) {
        return publicacionesService.crearAviso(datos);
    }

    @PatchMapping("/avisos/{id}")
    public Mono<Map<String, Object>> actualizarAviso(
            @PathVariable Long id,
            @RequestBody Map<String, Object> datos) {
        return publicacionesService.actualizarAviso(id, datos);
    }

    @DeleteMapping("/avisos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> eliminarAviso(@PathVariable Long id) {
        return publicacionesService.eliminarAviso(id);
    }
}
