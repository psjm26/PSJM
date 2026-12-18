package com.parroquia.sjm.service;

import com.parroquia.sjm.model.dto.UsuarioDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

@Service
public class UsuarioService {
    private static final Logger log = LoggerFactory.getLogger(UsuarioService.class);
    private final WebClient supabaseWebClient;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    public UsuarioService(WebClient supabaseWebClient, PasswordEncoder passwordEncoder, TokenService tokenService) {
        this.supabaseWebClient = supabaseWebClient;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    /**
     * Obtiene todos los usuarios
     */
    public Flux<UsuarioDTO> obtenerTodosLosUsuarios() {
        return supabaseWebClient.get()
                .uri("/rest/v1/usuarios?select=*")
                .retrieve()
                .bodyToFlux(UsuarioDTO.class)
                .onErrorResume(error -> {
                    log.error("Error al obtener usuarios: {}", error.getMessage());
                    return Flux.empty();
                });
    }

            public Flux<Map<String, Object>> obtenerSacerdotesActivos() {
            return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/rest/v1/usuarios")
                    .queryParam("select", "nombres,apellidos,cargo,activo")
                    .queryParam("activo", "eq.true")
                    .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .filter(row -> {
                    String cargo = String.valueOf(row.getOrDefault("cargo", ""))
                        .replace("á", "a")
                        .replace("é", "e")
                        .replace("í", "i")
                        .replace("ó", "o")
                        .replace("ú", "u")
                        .toLowerCase(java.util.Locale.ROOT)
                        .trim();
                    return cargo.equals("parroco")
                        || cargo.equals("administrador parroquial")
                        || cargo.equals("vicario");
                })
                .map(row -> {
                    Map<String, Object> sacerdote = new HashMap<>();
                    sacerdote.put("nombres", row.getOrDefault("nombres", ""));
                    sacerdote.put("apellidos", row.getOrDefault("apellidos", ""));
                    sacerdote.put("cargo", row.getOrDefault("cargo", ""));
                    return sacerdote;
                });
            }

    /**
     * Realiza login de usuario
     */
    public Mono<Map<String, Object>> login(String usuario, String clave) {
        String identificador = usuario == null ? "" : usuario.trim();
        if (identificador.isBlank()) {
            Map<String, Object> errorResult = new HashMap<>();
            errorResult.put("ok", false);
            errorResult.put("message", "Usuario o correo y contraseña son obligatorios");
            return Mono.just(errorResult);
        }

        String identificadorSupabase = identificador
                .replace(",", "")
                .replace("(", "")
                .replace(")", "")
                .replace("\"", "");
        if (identificadorSupabase.isBlank()) {
            Map<String, Object> errorResult = new HashMap<>();
            errorResult.put("ok", false);
            errorResult.put("message", "Usuario o contraseña incorrectos");
            return Mono.just(errorResult);
        }

        String correoNormalizado = identificadorSupabase.toLowerCase(java.util.Locale.ROOT);
        String filtroOr = "(usuario.eq." + identificadorSupabase
                + ",correo.eq." + correoNormalizado + ")";

        return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/usuarios")
                        .queryParam("or", filtroOr)
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .collectList()
                .flatMap(usuarios -> {
                    if (usuarios.isEmpty()) {
                        log.warn("Intento de login con usuario inexistente: {}", usuario);
                        Map<String, Object> errorResult = new java.util.HashMap<>();
                        errorResult.put("ok", false);
                        errorResult.put("message", "Usuario o contraseña incorrectos");
                        return Mono.just(errorResult);
                    }

                    Map<String, Object> usuarioData = usuarios.get(0);
                    String claveHash = (String) usuarioData.get("clave");

                    // Verificar contraseña
                    if (!passwordEncoder.matches(clave, claveHash)) {
                        log.warn("Contraseña incorrecta para usuario: {}", usuario);
                        Map<String, Object> errorResult = new java.util.HashMap<>();
                        errorResult.put("ok", false);
                        errorResult.put("message", "Usuario o contraseña incorrectos");
                        return Mono.just(errorResult);
                    }

                    // Verificar si está activo
                    Boolean activo = (Boolean) usuarioData.get("activo");
                    if (activo != null && !activo) {
                        log.warn("Intento de login con usuario inactivo: {}", usuario);
                        Map<String, Object> errorResult = new java.util.HashMap<>();
                        errorResult.put("ok", false);
                        errorResult.put("message", "Usuario inactivo");
                        return Mono.just(errorResult);
                    }

                    // Login exitoso
                    Map<String, Object> usuarioInfo = new java.util.HashMap<>();
                    usuarioInfo.put("id", usuarioData.getOrDefault("id", ""));
                    usuarioInfo.put("usuario", usuarioData.getOrDefault("usuario", ""));
                    usuarioInfo.put("nombres", usuarioData.getOrDefault("nombres", ""));
                    usuarioInfo.put("apellidos", usuarioData.getOrDefault("apellidos", ""));
                    usuarioInfo.put("cargo", usuarioData.getOrDefault("cargo", ""));
                    usuarioInfo.put("correo", usuarioData.getOrDefault("correo", ""));
                    usuarioInfo.put("telefono", usuarioData.getOrDefault("telefono", ""));
                    usuarioInfo.put("activo", true);

                    Map<String, Object> resultado = new java.util.HashMap<>();
                    resultado.put("ok", true);
                    resultado.put("message", "Login exitoso");
                    resultado.put("usuario", usuarioInfo);
                    resultado.put("token", tokenService.createToken(usuario, String.valueOf(usuarioInfo.get("cargo"))));

                    log.info("Login exitoso para usuario: {}", usuario);
                    return Mono.just(resultado);
                })
                .onErrorResume(error -> {
                    log.error("Error al realizar login: {}", error.getMessage());
                    Map<String, Object> errorResult = new java.util.HashMap<>();
                    errorResult.put("ok", false);
                    errorResult.put("message", "Error al conectar con la base de datos");
                    return Mono.just(errorResult);
                });
    }

    /**
     * Registra un nuevo usuario
     */
    public Mono<Map<String, Object>> registrarUsuario(Map<String, Object> nuevoUsuario) {
        String usuario = (String) nuevoUsuario.get("usuario");
        String clave = (String) nuevoUsuario.get("clave");
        String nombres = (String) nuevoUsuario.get("nombres");
        String apellidos = (String) nuevoUsuario.get("apellidos");
        String cargo = (String) nuevoUsuario.get("cargo");
        String telefono = (String) nuevoUsuario.getOrDefault("telefono", "");
        Object correoRecibido = nuevoUsuario.get("correo");
        String correo = correoRecibido instanceof String
                ? ((String) correoRecibido).trim().toLowerCase(java.util.Locale.ROOT)
                : "";

        // Validaciones
        if (usuario == null || usuario.trim().isEmpty() ||
            clave == null || clave.length() < 6 ||
            nombres == null || nombres.trim().isEmpty() ||
            apellidos == null || apellidos.trim().isEmpty() ||
            cargo == null || cargo.trim().isEmpty()) {
            return Mono.just(Map.of(
                    "ok", false,
                    "message", "Datos incompletos o inválidos"
            ));
        }

        // Validar que cargo sea válido
        if (!esCargoValido(cargo)) {
            return Mono.just(Map.of(
                    "ok", false,
                    "message", "Cargo no válido"
            ));
        }

        if (correo.isBlank()) {
            return Mono.just(Map.of(
                    "ok", false,
                    "message", "El correo electrónico es obligatorio"
            ));
        }

        if (!correo.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            return Mono.just(Map.of(
                    "ok", false,
                    "message", "El correo electrónico no es válido"
            ));
        }

        // Encriptar contraseña
        String claveEncriptada = passwordEncoder.encode(clave);

        // Preparar datos para Supabase
        Map<String, Object> usuarioSupabase = new HashMap<>();
        usuarioSupabase.put("usuario", usuario);
        usuarioSupabase.put("clave", claveEncriptada);
        usuarioSupabase.put("nombres", nombres);
        usuarioSupabase.put("apellidos", apellidos);
        usuarioSupabase.put("cargo", cargo);
        usuarioSupabase.put("telefono", telefono);
        usuarioSupabase.put("activo", true);
        usuarioSupabase.put("correo", correo);

        return supabaseWebClient.post()
                .uri("/rest/v1/usuarios")
                .bodyValue(usuarioSupabase)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                    response.bodyToMono(String.class)
                            .flatMap(errorBody -> {
                                if (errorBody.contains("duplicate key")) {
                                    if (errorBody.contains("correo")) {
                                        return Mono.error(new RuntimeException("El correo ya está asociado a otra cuenta"));
                                    }
                                    return Mono.error(new RuntimeException("El usuario ya existe"));
                                }
                                return Mono.error(new RuntimeException("Error al guardar usuario: " + errorBody));
                            })
                )
                .bodyToMono(String.class)
                .defaultIfEmpty("")
                .flatMap(response -> {
                    log.info("Usuario registrado exitosamente: {}", usuario);
                    Map<String, Object> resultado = new java.util.HashMap<>();
                    resultado.put("ok", true);
                    resultado.put("message", "Usuario registrado exitosamente");
                    Map<String, Object> usuarioInfo = new HashMap<>();
                    usuarioInfo.put("usuario", usuario);
                    usuarioInfo.put("nombres", nombres);
                    usuarioInfo.put("apellidos", apellidos);
                    usuarioInfo.put("cargo", cargo);
                    usuarioInfo.put("telefono", telefono);
                    usuarioInfo.put("activo", true);
                    usuarioInfo.put("correo", correo);
                    resultado.put("usuario", usuarioInfo);
                    resultado.put("token", tokenService.createToken(usuario, cargo));
                    return Mono.just(resultado);
                })
                .onErrorResume(error -> {
                    log.error("Error al registrar usuario: {}", error.getMessage());
                    Map<String, Object> errorResult = new java.util.HashMap<>();
                    errorResult.put("ok", false);
                    errorResult.put("message", error.getMessage());
                    return Mono.just(errorResult);
                });
    }

    /**
     * Valida que el cargo sea uno de los permitidos
     */
    private boolean esCargoValido(String cargo) {
        return cargo.equals("Párroco") ||
               cargo.equals("Administrador Parroquial") ||
               cargo.equals("Administrador") ||
               cargo.equals("Vicario") ||
               cargo.equals("Sacristán") ||
               cargo.equals("Secretaria");
    }

}

