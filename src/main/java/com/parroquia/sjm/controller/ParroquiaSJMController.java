package com.parroquia.sjm.controller;

import com.parroquia.sjm.model.dto.BautizosDTO;
import com.parroquia.sjm.model.dto.MisaParticularDTO;
import com.parroquia.sjm.model.dto.MisaComunitariaDTO;
import com.parroquia.sjm.model.response.Horario.HorarioMisas;
import com.parroquia.sjm.model.response.MisaDisponibilidadResponse;
import com.parroquia.sjm.model.response.MisasConsultaResponse;
import com.parroquia.sjm.service.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/psjm")
public class ParroquiaSJMController {

    private final MisaParticularService misaParticularService;
    private final MisaComunitariaService misaComunitariaService;
    private final BautizosService bautizosService;
    private final HorarioService horarioService;
    private final UsuarioService usuarioService;
    private final DocumentoService documentoService;
    private final ReporteService reporteService;
    private final SacramentoService sacramentoService;
    private final ConsultaService consultaService;
    private final ConfirmacionesService confirmacionesService;
    private final PublicacionesParroquialesService publicacionesService;
    private final PasswordResetService passwordResetService;

    private static final String MS_WORD_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    public ParroquiaSJMController(MisaParticularService misaParticularService,
                                  MisaComunitariaService misaComunitariaService,
                                  BautizosService bautizosService,
                                  HorarioService horarioService,
                                  UsuarioService usuarioService,
                                  DocumentoService documentoService,
                                  ReporteService reporteService,
                                  SacramentoService sacramentoService,
                                  ConsultaService consultaService,
                                  ConfirmacionesService confirmacionesService,
                                  PublicacionesParroquialesService publicacionesService,
                                  PasswordResetService passwordResetService) {
        this.misaParticularService = misaParticularService;
        this.misaComunitariaService = misaComunitariaService;
        this.bautizosService = bautizosService;
        this.horarioService = horarioService;
        this.usuarioService = usuarioService;
        this.documentoService = documentoService;
        this.reporteService = reporteService;
        this.sacramentoService = sacramentoService;
        this.consultaService = consultaService;
        this.confirmacionesService = confirmacionesService;
        this.publicacionesService = publicacionesService;
        this.passwordResetService = passwordResetService;
    }

    @GetMapping("/health")
    public Mono<String> healthCheck() {
        return Mono.just("OK");
    }

    // ── AUTENTICACIÓN ──

    /**
     * Login de usuario
     * Body: { "usuario": "usuario o correo", "clave": "..." }
     */
    @PostMapping("/usuarios/login")
    public Mono<Map<String, Object>> login(@RequestBody Map<String, Object> credentials) {
        String usuario = (String) credentials.get("usuario");
        String clave = (String) credentials.get("clave");
        return usuarioService.login(usuario, clave);
    }

    /**
     * Registrar nuevo usuario
     * Body: { "usuario": "...", "correo": "...", "clave": "...", "nombres": "...", "apellidos": "...", "cargo": "..." }
     */
    @PostMapping("/usuarios/registrar")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> registrarUsuario(@RequestBody Map<String, Object> nuevoUsuario) {
        return usuarioService.registrarUsuario(nuevoUsuario);
    }

    @PostMapping("/usuarios/solicitar-recuperacion")
    public Mono<ResponseEntity<Map<String, Object>>> solicitarRecuperacionClave(
            @RequestBody Map<String, String> solicitud) {
        return passwordResetService.solicitarRecuperacion(solicitud.get("identificador"))
                .map(ResponseEntity::ok);
    }

    @PostMapping("/usuarios/restablecer-clave")
    public Mono<ResponseEntity<Map<String, Object>>> restablecerClave(
            @RequestBody Map<String, String> solicitud) {
        return passwordResetService.restablecerClave(
                        solicitud.get("identificador"),
                        solicitud.get("codigo"),
                        solicitud.get("nuevaClave"))
                .map(ResponseEntity::ok);
    }

    @GetMapping("/usuarios/sacerdotes")
    public Flux<Map<String, Object>> consultarSacerdotesActivos() {
        return usuarioService.obtenerSacerdotesActivos();
    }

    @GetMapping("/consultar/horario")
    public Flux<HorarioMisas> consultarHorarioMisas(
            @RequestParam String fechaInicio,
            @RequestParam String fechaFin) {
        return horarioService.obtenerHorarios(fechaInicio, fechaFin);
    }

    @PostMapping("/guardar/evento")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> guardarEvento(@RequestBody Map<String, Object> evento) {
        return horarioService.guardarEvento(evento);
    }

    // ── Escrituras críticas multi-tabla (migradas desde Angular) ──

    /** Guarda una misa particular + horario (con idMisa compartido) */
    @PostMapping("/guardar/misaparticular")
    public Mono<Map<String, Object>> guardarMisaParticularCompleta(@RequestBody Map<String, Object> body) {
        return misaParticularService.guardarMisaParticular((Map<String, Object>) body.get("misa"))
                .thenReturn(Map.of("ok", true, "message", "Misa particular guardada"));
    }

    /** Guarda una misa comunitaria (1 o mas recibos) + horario (con idMisa compartido) */
    @PostMapping("/guardar/misacomunitaria")
    public Mono<Map<String, Object>> guardarMisaComunitariaCompleta(@RequestBody Map<String, Object> body) {
        Object misaObj = body.get("misa");
        if (misaObj instanceof java.util.List) {
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> lista = (java.util.List<Map<String, Object>>) misaObj;
            return misaComunitariaService.guardarMisasComunitarias(lista)
                    .thenReturn(Map.of("ok", true, "message", "Misa comunitaria guardada"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> misa = (Map<String, Object>) misaObj;
        return misaComunitariaService.guardarMisaComunitaria(misa)
                .thenReturn(Map.of("ok", true, "message", "Misa comunitaria guardada"));
    }

    /** Elimina horario + misas_particulares/misas_comunitarias por idMisa */
    @DeleteMapping("/eliminar/misa")
    public Mono<Map<String, Object>> eliminarMisaPorIdMisa(@RequestParam String idMisa, @RequestParam(defaultValue = "particular") String tipo) {
        Mono<Map<String, Object>> h = horarioService.eliminarEventoPorIdMisa(idMisa);
        Mono<Map<String, Object>> m = "comunitaria".equals(tipo)
                ? misaComunitariaService.eliminarMisaComunitariaPorIdMisa(idMisa)
                : misaParticularService.eliminarMisaParticularPorIdMisa(idMisa);
        return Mono.zip(h, m).thenReturn(Map.of("ok", true, "message", "Misa eliminada (horario + tabla)"));
    }

    /** Actualiza misas_particulares por idMisa */
    @PatchMapping("/actualizar/misaparticular")
    public Mono<Map<String, Object>> actualizarMisaParticularPorIdMisa(@RequestParam String idMisa, @RequestBody Map<String, Object> cambios) {
        return misaParticularService.actualizarMisaParticularPorIdMisa(idMisa, cambios);
    }

    /** Actualiza misas_comunitarias por idMisa (todos los recibos con ese idMisa) */
    @PatchMapping("/actualizar/misacomunitaria")
    public Mono<Map<String, Object>> actualizarMisaComunitariaPorIdMisa(@RequestParam String idMisa, @RequestBody Map<String, Object> cambios) {
        return misaComunitariaService.actualizarMisaComunitariaPorIdMisa(idMisa, cambios);
    }

    /** Elimina un recibo especifico por idMisa + numRecibo */
    @DeleteMapping("/eliminar/recibo")
    public Mono<Map<String, Object>> eliminarReciboComunitario(@RequestParam String idMisa, @RequestParam String numRecibo) {
        return misaComunitariaService.eliminarReciboComunitario(idMisa, numRecibo);
    }

    /** Actualiza un recibo especifico de misa comunitaria por su ID propio */
    @PatchMapping("/actualizar/recibo")
    public Mono<Map<String, Object>> actualizarReciboComunitario(@RequestParam Long id, @RequestBody Map<String, Object> cambios) {
        return misaComunitariaService.actualizarReciboComunitario(id, cambios);
    }

    // ── Lecturas genéricas (migradas del frontend directo) ──

    @GetMapping("/consultar/tabla")
    public Mono<java.util.List<Map<String, Object>>> consultarTabla(
            @RequestParam String tabla,
            @RequestParam(required = false) Map<String, String> filtros,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            @RequestParam(required = false) String order) {
        return consultaService.consultar(tabla, filtros, limit, offset, order);
    }

    @GetMapping("/consultar/tabla/count")
    public Mono<Long> contarTabla(
            @RequestParam String tabla,
            @RequestParam(required = false) Map<String, String> filtros) {
        return consultaService.contar(tabla, filtros);
    }

    // ── Consulta de recibo por numero (Misa Particular o Comunitaria) ──

    @GetMapping("/consultar/recibo")
    public Mono<Map<String, Object>> consultarRecibo(@RequestParam String numRecibo) {
        Map<String, String> filtros = Map.of("numRecibo", "eq." + numRecibo);
        Mono<java.util.List<Map<String, Object>>> particular = consultaService.consultar("misas_particulares", filtros, 1, 0, null);
        Mono<java.util.List<Map<String, Object>>> comunitaria = consultaService.consultar("misas_comunitarias", filtros, 1, 0, null);
        return Mono.zip(particular, comunitaria).map(tuple -> {
            Map<String, Object> res = new java.util.HashMap<>();
            if (tuple.getT1() != null && !tuple.getT1().isEmpty()) {
                res.put("tipo", "Misa Particular");
                res.put("recibo", tuple.getT1().get(0));
            } else if (tuple.getT2() != null && !tuple.getT2().isEmpty()) {
                res.put("tipo", "Misa Comunitaria");
                res.put("recibo", tuple.getT2().get(0));
            } else {
                res.put("tipo", "NO_ENCONTRADO");
                res.put("recibo", null);
            }
            return res;
        });
    }

    // ── Sacramentos: Bautizos, Confirmaciones, Matrimonios (migrados del frontend directo) ──

    @PostMapping("/guardar/sacramento")
    public Mono<Map<String, Object>> guardarSacramento(@RequestParam String tabla, @RequestBody Map<String, Object> body) {
        return sacramentoService.insertar(tabla, body);
    }

    @PatchMapping("/actualizar/sacramento")
    public Mono<Map<String, Object>> actualizarSacramento(@RequestParam String tabla, @RequestParam Long id, @RequestBody Map<String, Object> body) {
        return sacramentoService.actualizar(tabla, id, body);
    }

    @DeleteMapping("/eliminar/sacramento")
    public Mono<Map<String, Object>> eliminarSacramento(@RequestParam String tabla, @RequestParam Long id) {
        return sacramentoService.eliminar(tabla, id);
    }

    @PatchMapping("/actualizar/evento")
    public Mono<Map<String, Object>> actualizarEvento(@RequestParam Long id, @RequestBody Map<String, Object> cambios) {
        return horarioService.actualizarEvento(id, cambios);
    }

    @PatchMapping("/actualizar/horario/idmisa")
    public Mono<Map<String, Object>> actualizarHorarioPorIdMisa(@RequestParam String idMisa, @RequestBody Map<String, Object> cambios) {
        return horarioService.actualizarEventoPorIdMisa(idMisa, cambios);
    }

    @DeleteMapping("/eliminar/evento")
    public Mono<Map<String, Object>> eliminarEvento(@RequestParam Long id) {
        return horarioService.eliminarEvento(id);
    }

    @PostMapping("/guardar/bautizo")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Void> guardarBautizo(@RequestBody BautizosDTO bautizo) {
        return bautizosService.guardarBautizo(bautizo);
    }

    @PostMapping("/agregar/intencion")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Void> agregarIntencion(
            @RequestParam String tipoIntencion,
            @RequestBody Map<String, Object> datos) {
        
        if ("Particular".equalsIgnoreCase(tipoIntencion)) {
            return misaParticularService.guardarMisaParticular(datos);
        } else if ("Comunitaria".equalsIgnoreCase(tipoIntencion)) {
            return misaComunitariaService.guardarMisaComunitaria(datos);
        } else {
            return Mono.error(new IllegalArgumentException("Tipo de intención no válido: " + tipoIntencion));
        }
    }

    @GetMapping("/consultar/misa-disponible")
    public Mono<MisaDisponibilidadResponse> consultarMisaDisponible(
            @RequestParam String fecha,
            @RequestParam String hora) {
        
        Mono<Boolean> particularExiste = misaParticularService.existeMisaParticular(fecha, hora);
        Mono<Boolean> comunitariaExiste = misaComunitariaService.existeMisaComunitaria(fecha, hora);

        return Mono.zip(particularExiste, comunitariaExiste)
                .map(tuple -> {
                    boolean existe = tuple.getT1() || tuple.getT2();
                    return new MisaDisponibilidadResponse(existe ? "S" : "N");
                });
    }

    /**
     * Consulta unificada de misas particulares y comunitarias por rango de fechas.
     */
    @GetMapping("/consultar/misas")
    public Mono<MisasConsultaResponse> consultarMisas(
            @RequestParam String fechaInicio,
            @RequestParam String fechaFin) {
        
        Mono<java.util.List<MisaParticularDTO>> particularList = 
            misaParticularService.consultarMisasParticularesRango(fechaInicio, fechaFin).collectList();
        
        Mono<java.util.List<MisaComunitariaDTO>> comunitariaList = 
            misaComunitariaService.consultarMisasComunitariasRango(fechaInicio, fechaFin).collectList();

        return Mono.zip(particularList, comunitariaList)
                .map(tuple -> new MisasConsultaResponse(tuple.getT1(), tuple.getT2()));
    }

    @GetMapping("/exportar/constancia/bautizo")
    public Mono<ResponseEntity<byte[]>> exportarBautizo(@RequestParam Long id) {
        return bautizosService.exportarCertificadoBautizo(id)
                .map(reporte -> {
                    String nombreArchivo = "Constancia_" + reporte.nombrePersona().replace(" ", "_") + ".docx";
                    return ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + nombreArchivo)
                            .contentType(MediaType.parseMediaType(MS_WORD_TYPE))
                            .body(reporte.contenido());
                });
    }

    @GetMapping("/exportar/constancia/confirmacion")
    public Mono<ResponseEntity<byte[]>> exportarConfirmacion(@RequestParam Long id) {
        return confirmacionesService.exportarCertificadoConfirmacion(id)
                .map(reporte -> {
                    String nombreArchivo = "Constancia_Confirmacion_" + reporte.nombrePersona().replace(" ", "_") + ".docx";
                    return ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + nombreArchivo)
                            .contentType(MediaType.parseMediaType(MS_WORD_TYPE))
                            .body(reporte.contenido());
                });
    }

    @GetMapping("/exportar/misaparticular")
    public Mono<ResponseEntity<byte[]>> exportarMisasParticulares(@RequestParam String fecha) {
        return misaParticularService.exportarMisasParticulares(fecha)
                .map(bytes -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Misas_Particulares_" + fecha + ".docx")
                        .contentType(MediaType.parseMediaType(MS_WORD_TYPE))
                        .body(bytes));
    }

    @GetMapping("/exportar/misacomunitaria")
    public Mono<ResponseEntity<byte[]>> exportarMisaComunitaria(
            @RequestParam String fecha,
            @RequestParam String hora) {
        
        String horaCorta = hora.contains(":") ? hora.split(":")[0] : hora;

        return misaComunitariaService.exportarMisaComunitaria(fecha, hora)
                .map(bytes -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Misa_Comunitaria_" + fecha + "_" + horaCorta + ".docx")
                        .contentType(MediaType.parseMediaType(MS_WORD_TYPE))
                        .body(bytes));
    }

    @GetMapping("/reporte/ingresos")
    public Mono<ResponseEntity<byte[]>> exportarReporteIngresos(@RequestParam String fecha) {
        return reporteService.generarReporteIngresos(fecha)
                .map(bytes -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Reporte_Ingresos_" + fecha + ".xlsx")
                        .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                        .body(bytes));
    }

    @GetMapping("/reporte/ingresos/mensual")
    public Mono<ResponseEntity<byte[]>> exportarReporteIngresosMensual(@RequestParam String mes) {
        return reporteService.generarReporteIngresosMensual(mes)
                .map(bytes -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=Reporte_Ingresos_" + mes + ".xlsx")
                        .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                        .body(bytes));
    }

    /**
     * Sirve un documento .docx (guía de instalación, manual de usuario, etc.)
     * almacenado en resources/templates/manuales/.
     * El frontend lo convierte a HTML con Mammoth.js para vista previa,
     * y puede descargarlo como archivo .docx original.
     */
    @GetMapping("/consultar/documento")
    public Mono<ResponseEntity<byte[]>> consultarDocumento(@RequestParam String nombre) {
        return documentoService.obtenerDocumento(nombre)
                .map(reporte -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=" + reporte.nombreArchivo())
                        .contentType(MediaType.parseMediaType(MS_WORD_TYPE))
                        .body(reporte.contenido()));
    }

    /**
     * Sirve un instalador .rar (Windows, Android, iOS) almacenado en
     * resources/templates/instaladores/. Se descarga como attachment.
     */
    @GetMapping("/descargar/instalador")
    public Mono<ResponseEntity<byte[]>> descargarInstalador(@RequestParam String nombre) {
        return documentoService.obtenerInstalador(nombre)
                .map(reporte -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + reporte.nombreArchivo())
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .body(reporte.contenido()));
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
