package com.parroquia.sjm.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int CODE_DIGITS = 8;
    private static final int MAX_ATTEMPTS = 5;
    private static final int CODE_TTL_MINUTES = 10;
    private static final int REQUEST_COOLDOWN_SECONDS = 60;
    private static final String GENERIC_REQUEST_MESSAGE =
            "Si los datos corresponden a una cuenta con correo registrado, enviaremos un código de recuperación.";
    private static final String INVALID_CODE_MESSAGE = "El código es inválido, venció o ya fue utilizado.";
    private static final Pattern SUPABASE_ERROR_CODE_PATTERN =
            Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern SENDER_WITH_NAME_PATTERN =
            Pattern.compile("^\\s*(.+?)\\s*<([^<>\\s]+@[^<>\\s]+)>\\s*$");
    private static final String DEFAULT_SENDER_NAME = "Parroquia San Juan Macías";

    private final WebClient supabaseWebClient;
    private final WebClient brevoWebClient;
    private final PasswordEncoder passwordEncoder;
    private final String senderEmail;
    private final String senderName;
    private final String brevoApiKey;
    private final List<Map<String, Object>> inlineImages;

    public PasswordResetService(
            WebClient supabaseWebClient,
            PasswordEncoder passwordEncoder,
            @Value("${brevo.api-key:}") String brevoApiKey,
            @Value("${brevo.from:}") String senderEmail,
            @Value("${brevo.sender-name:Parroquia San Juan Macías}") String senderName
    ) {
        this.supabaseWebClient = supabaseWebClient;
        this.passwordEncoder = passwordEncoder;
        this.brevoApiKey = brevoApiKey == null ? "" : brevoApiKey.trim();
        this.senderEmail = senderEmail == null ? "" : senderEmail.trim();
        this.senderName = (senderName == null || senderName.isBlank()) ? DEFAULT_SENDER_NAME : senderName.trim();
        this.brevoWebClient = WebClient.builder()
                .baseUrl("https://api.brevo.com")
                .defaultHeader("api-key", this.brevoApiKey)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
        this.inlineImages = List.of(
                cargarAdjuntoInline("images/LogoSJM.png", "LogoSJM.png"),
                cargarAdjuntoInline("images/LogoMarcaAgua.png", "LogoMarcaAgua.png")
        );
    }

    public Mono<Map<String, Object>> solicitarRecuperacion(String identificador) {
        String valor = normalizarIdentificador(identificador);
        if (valor.isBlank() || valor.length() > 254) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Ingrese un usuario o correo válido."));
        }

        return buscarUsuario(valor)
                .flatMap(usuario -> {
                    if (Boolean.FALSE.equals(usuario.activo()) || usuario.correo() == null
                            || usuario.correo().isBlank()) {
                        return respuestaGenerica();
                    }

                    return tieneSolicitudReciente(usuario.id())
                            .flatMap(reciente -> reciente
                                    ? respuestaGenerica()
                                    : crearYEnviarCodigo(usuario));
                })
                .switchIfEmpty(respuestaGenerica());
    }

    public Mono<Map<String, Object>> restablecerClave(
            String identificador,
            String codigo,
            String nuevaClave
    ) {
        String valor = normalizarIdentificador(identificador);
        if (valor.isBlank() || valor.length() > 254) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE));
        }
        if (codigo == null || !codigo.matches("\\d{" + CODE_DIGITS + "}")) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE));
        }
        if (nuevaClave == null || nuevaClave.length() < 6
                || nuevaClave.getBytes(StandardCharsets.UTF_8).length > 72) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "La nueva clave debe tener entre 6 y 72 bytes."));
        }

        return buscarUsuario(valor)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE)))
                .flatMap(usuario -> obtenerCodigoVigente(usuario.id())
                        .switchIfEmpty(Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE)))
                        .flatMap(codigoGuardado -> validarCodigo(usuario, codigoGuardado, codigo, nuevaClave)));
    }

    private Mono<Map<String, Object>> validarCodigo(
            UsuarioRecuperacion usuario,
            CodigoRecuperacion codigoGuardado,
            String codigo,
            String nuevaClave
    ) {
        int intentos = codigoGuardado.intentos() == null ? 0 : codigoGuardado.intentos();
        if (intentos >= MAX_ATTEMPTS) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE));
        }

        if (codigoGuardado.codigoHash() == null
                || !passwordEncoder.matches(codigo, codigoGuardado.codigoHash())) {
            return registrarIntentoFallido(codigoGuardado)
                    .then(Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE)));
        }

        return consumirCodigo(codigoGuardado.id())
                .flatMap(consumido -> {
                    if (!consumido) {
                        return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, INVALID_CODE_MESSAGE));
                    }
                    return actualizarClave(usuario.id(), passwordEncoder.encode(nuevaClave))
                            .thenReturn(Map.of(
                                    "ok", true,
                                    "message", "La clave se restableció correctamente. Ya puede iniciar sesión."
                            ));
                });
    }

    private Mono<UsuarioRecuperacion> buscarUsuario(String identificador) {
        boolean pareceCorreo = identificador.indexOf('@') >= 0;
        Mono<UsuarioRecuperacion> porUsuario = buscarPor("usuario", identificador);
        Mono<UsuarioRecuperacion> porCorreo = buscarPor("correo", identificador.toLowerCase(Locale.ROOT));
        return pareceCorreo ? porCorreo.switchIfEmpty(porUsuario) : porUsuario.switchIfEmpty(porCorreo);
    }

    private Mono<UsuarioRecuperacion> buscarPor(String columna, String valor) {
        return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/usuarios")
                        .queryParam("select", "id,usuario,correo,activo")
                        .queryParam(columna, "eq.{valor}")
                        .queryParam("limit", "1")
                        .build(valor))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "buscar usuario"))
                .bodyToFlux(UsuarioRecuperacion.class)
                .next();
    }

    private Mono<Boolean> tieneSolicitudReciente(Long usuarioId) {
        String desde = OffsetDateTime.now(ZoneOffset.UTC)
                .minusSeconds(REQUEST_COOLDOWN_SECONDS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/recuperacion_claves")
                        .queryParam("select", "id")
                        .queryParam("usuario_id", "eq." + usuarioId)
                        .queryParam("created_at", "gte.{desde}")
                        .queryParam("limit", "1")
                        .build(desde))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "revisar límite de solicitudes"))
                .bodyToFlux(IdRow.class)
                .hasElements();
    }

    private Mono<Map<String, Object>> crearYEnviarCodigo(UsuarioRecuperacion usuario) {
        String codigo = String.format(Locale.ROOT, "%0" + CODE_DIGITS + "d",
                SECURE_RANDOM.nextInt(100_000_000));
        OffsetDateTime ahora = OffsetDateTime.now(ZoneOffset.UTC);

        Map<String, Object> nuevoCodigo = Map.of(
                "usuario_id", usuario.id(),
                "codigo_hash", passwordEncoder.encode(codigo),
                "intentos", 0,
                "expira_en", ahora.plusMinutes(CODE_TTL_MINUTES).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        );

        return invalidarCodigosPendientes(usuario.id())
                .then(supabaseWebClient.post()
                        .uri("/rest/v1/recuperacion_claves")
                        .header("Prefer", "return=representation")
                        .bodyValue(nuevoCodigo)
                        .retrieve()
                        .onStatus(HttpStatusCode::isError,
                                response -> errorSupabase(response, "guardar código de recuperación"))
                        .bodyToFlux(CodigoRecuperacion.class)
                        .next()
                        .switchIfEmpty(Mono.error(new IllegalStateException(
                                "Supabase no devolvió el código de recuperación creado."))))
                .flatMap(codigoGuardado -> enviarCorreo(
                                usuario.correo(), usuario.usuario(), codigo)
                                .thenReturn(Map.<String, Object>of(
                                        "ok", true,
                                        "message", GENERIC_REQUEST_MESSAGE
                                ))
                        .onErrorResume(error -> {
                                            log.error("No se pudo enviar un correo de recuperación: {}",
                                            resumirCausaCorreo(error));
                            return marcarCodigoUsado(codigoGuardado.id())
                                    .onErrorResume(limpiezaError -> {
                                        log.error("No se pudo invalidar el código de recuperación después del fallo de correo");
                                        return Mono.empty();
                                    })
                                    .then(Mono.error(new ResponseStatusException(
                                            HttpStatus.SERVICE_UNAVAILABLE,
                                            "No se pudo enviar el correo de recuperación. Intente nuevamente más tarde."
                                    )));
                        }));
    }

    private Mono<Void> enviarCorreo(
            String correo,
            String nombreUsuario,
            String codigo
    ) {
        Map<String, String> remitente = construirRemitente(senderEmail, senderName);
        if (brevoApiKey.isBlank() || remitente.get("email").isBlank()) {
            return Mono.error(new IllegalStateException(
                    "Falta configurar BREVO_API_KEY o BREVO_FROM en el backend."));
        }

        String textoPlano = """
                Recibimos una solicitud para restablecer la clave de su cuenta.

                Su usuario es: %s
                Código de seguridad: %s

                El código vence en %d minutos y solo se puede utilizar una vez. No lo comparta con nadie.
                Si usted no solicitó este cambio, puede ignorar este correo.
                """.formatted(nombreUsuario, codigo, CODE_TTL_MINUTES);

        Map<String, Object> destinatario = (nombreUsuario != null && !nombreUsuario.isBlank())
                ? Map.of("email", correo, "name", nombreUsuario)
                : Map.of("email", correo);

        Map<String, Object> solicitudCorreo = Map.of(
                "sender", remitente,
                "to", List.of(destinatario),
                "subject", "Código de seguridad solicitado - Parroquia San Juan Macías",
                "htmlContent", construirHtmlCorreo(
                        nombreUsuario, codigo, CODE_TTL_MINUTES),
                "textContent", textoPlano,
                "attachment", inlineImages
        );

        return brevoWebClient.post()
                .uri("/v3/smtp/email")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(solicitudCorreo)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorBrevo(response))
                .bodyToMono(String.class)
                .then();
    }

    static Map<String, String> construirRemitente(String rawFrom, String defaultName) {
        String fallbackName = (defaultName == null || defaultName.isBlank())
                ? DEFAULT_SENDER_NAME
                : defaultName.trim();
        if (rawFrom == null || rawFrom.isBlank()) {
            return Map.of("name", fallbackName, "email", "");
        }
        String trimmed = rawFrom.trim();
        Matcher matcher = SENDER_WITH_NAME_PATTERN.matcher(trimmed);
        if (matcher.matches()) {
            String name = matcher.group(1).trim().replaceAll("^\"|\"$", "").trim();
            String email = matcher.group(2).trim();
            return Map.of(
                    "name", name.isBlank() ? fallbackName : name,
                    "email", email
            );
        }
        return Map.of("name", fallbackName, "email", trimmed);
    }

    static Map<String, Object> cargarAdjuntoInline(
            String rutaRecurso,
            String nombreArchivo
    ) {
        try {
            String contenido = Base64.getEncoder().encodeToString(
                    new ClassPathResource(rutaRecurso).getContentAsByteArray());
            return Map.of(
                    "name", nombreArchivo,
                    "content", contenido
            );
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo cargar un recurso gráfico del correo.", error);
        }
    }

    private Mono<? extends Throwable> errorBrevo(ClientResponse response) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(body -> new IllegalStateException(
                        "Brevo rechazó el correo (HTTP " + response.statusCode().value() + "): " + body));
    }

    static String construirHtmlCorreo(
            String nombreUsuario,
            String codigo,
            int minutosVigencia
    ) {
        return """
                    <!doctype html>
                    <html lang="es">
                    <head>
                      <meta charset="UTF-8">
                      <meta name="viewport" content="width=device-width, initial-scale=1.0">
                      <title>Recuperación de clave</title>
                    </head>
                    <body style="margin:0;padding:0;background-color:#f3f5f7;font-family:Arial,Helvetica,sans-serif;color:#263445;">
                      <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#f3f5f7;padding:32px 12px;">
                        <tr>
                          <td align="center">
                            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="max-width:560px;background-color:#ffffff;border:1px solid #e4e8ec;border-radius:12px;overflow:hidden;">
                              <tr>
                                <td align="center" style="padding:28px 24px 22px;background-color:#17324d;border-bottom:4px solid #c9a45c;">
                                  <img src="cid:LogoSJM.png" width="64" height="64" alt="Emblema de la Parroquia San Juan Macías" style="display:block;width:64px;height:64px;margin:0 auto 12px;border:0;border-radius:50%;background-color:#ffffff;">
                                  <div style="font-size:19px;line-height:26px;font-weight:bold;color:#ffffff;">Parroquia San Juan Macías</div>
                                  <div style="margin-top:4px;font-size:13px;line-height:20px;color:#d9e2ea;">Aviso de seguridad de su cuenta</div>
                                </td>
                              </tr>
                              <tr>
                                <td style="padding:32px 30px 28px;background-color:#ffffff;">
                                  <div style="max-height:0;overflow:visible;text-align:center;">
                                    <img src="cid:LogoMarcaAgua.png" width="320" alt="" style="display:block;width:320px;max-width:100%;height:auto;margin:16px auto 0;border:0;">
                                  </div>
                                  <div style="opacity:0.999;">
                                    <h1 style="margin:0 0 14px;font-size:22px;line-height:30px;font-weight:600;color:#17324d;">Código de seguridad solicitado</h1>
                                    <p style="margin:0 0 22px;font-size:15px;line-height:24px;color:#4b5968;">Recibimos una solicitud para restablecer la clave de su cuenta.</p>
                                    <p style="margin:0 0 18px;font-size:15px;line-height:22px;color:#4b5968;">Su usuario es: <strong style="color:#17324d;">{{usuario}}</strong></p>
                                    <div style="margin:0 0 22px;padding:18px 12px;text-align:center;background-color:#f7f8fa;border:1px solid #e4e8ec;border-radius:8px;">
                                      <div style="font-size:14px;line-height:22px;color:#697887;">Código de seguridad:</div>
                                      <div style="margin-top:8px;font-size:32px;line-height:40px;font-weight:bold;letter-spacing:8px;color:#17324d;">{{codigo}}</div>
                                    </div>
                                    <p style="margin:0 0 12px;font-size:14px;line-height:22px;color:#4b5968;">El código vence en <strong>{{minutos}} minutos</strong> y solo puede utilizarse una vez.</p>
                                    <p style="margin:0;font-size:14px;line-height:22px;color:#4b5968;">Por seguridad, no comparta este código con nadie. Si no solicitó el cambio, ignore este mensaje; su clave actual seguirá siendo válida.</p>
                                  </div>
                                </td>
                              </tr>
                              <tr>
                                <td style="padding:18px 24px;background-color:#f7f8fa;border-top:1px solid #e4e8ec;text-align:center;">
                                  <p style="margin:0;font-size:12px;line-height:19px;color:#74808c;">Mensaje automático de la Parroquia San Juan Macías.<br>Por favor, no responda a este correo.</p>
                                </td>
                              </tr>
                            </table>
                          </td>
                        </tr>
                      </table>
                    </body>
                    </html>
                    """
                .replace("{{usuario}}", org.springframework.web.util.HtmlUtils.htmlEscape(nombreUsuario))
                .replace("{{codigo}}", codigo)
                .replace("{{minutos}}", Integer.toString(minutosVigencia));
    }

    static String resumirCausaCorreo(Throwable error) {
        StringBuilder resumen = new StringBuilder();
        Throwable causa = error;
        int profundidad = 0;
        while (causa != null && profundidad < 5) {
            if (profundidad > 0) {
                resumen.append(" <- ");
            }
            resumen.append(causa.getClass().getSimpleName());
            String mensaje = causa.getMessage();
            if (mensaje != null && !mensaje.isBlank()) {
                String mensajeSeguro = mensaje
                        .replaceAll("(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[correo oculto]")
                        .replaceAll("\\bxkeysib-[A-Za-z0-9_-]+\\b", "[clave Brevo oculta]")
                        .replaceAll("\\b\\d{8}\\b", "[código oculto]");
                resumen.append(": ").append(mensajeSeguro);
            }
            causa = causa.getCause();
            profundidad++;
        }
        return resumen.toString();
    }

    private Mono<CodigoRecuperacion> obtenerCodigoVigente(Long usuarioId) {
        String ahora = OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        return supabaseWebClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/rest/v1/recuperacion_claves")
                        .queryParam("select", "id,codigo_hash,intentos")
                        .queryParam("usuario_id", "eq." + usuarioId)
                        .queryParam("usado", "eq.false")
                        .queryParam("expira_en", "gt.{ahora}")
                        .queryParam("order", "created_at.desc")
                        .queryParam("limit", "1")
                        .build(ahora))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "consultar código de recuperación"))
                .bodyToFlux(CodigoRecuperacion.class)
                .next();
    }

    private Mono<Void> registrarIntentoFallido(CodigoRecuperacion codigo) {
        int intentos = (codigo.intentos() == null ? 0 : codigo.intentos()) + 1;
        Map<String, Object> cambios = new HashMap<>();
        cambios.put("intentos", intentos);
        if (intentos >= MAX_ATTEMPTS) {
            cambios.put("usado", true);
        }

        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/recuperacion_claves")
                        .queryParam("id", "eq." + codigo.id())
                        .queryParam("usado", "eq.false")
                        .build())
                .header("Prefer", "return=minimal")
                .bodyValue(cambios)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "registrar intento de recuperación"))
                .bodyToMono(Void.class);
    }

    private Mono<Boolean> consumirCodigo(Long codigoId) {
        String ahora = OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/recuperacion_claves")
                        .queryParam("id", "eq." + codigoId)
                        .queryParam("usado", "eq.false")
                        .queryParam("expira_en", "gt.{ahora}")
                        .build(ahora))
                .header("Prefer", "return=representation")
                .bodyValue(Map.of("usado", true))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "consumir código de recuperación"))
                .bodyToFlux(IdRow.class)
                .hasElements();
    }

    private Mono<Void> actualizarClave(Long usuarioId, String claveHash) {
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/usuarios")
                        .queryParam("id", "eq." + usuarioId)
                        .build())
                .header("Prefer", "return=representation")
                .bodyValue(Map.of("clave", claveHash))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "actualizar clave"))
                .bodyToFlux(IdRow.class)
                .hasElements()
                .flatMap(actualizado -> actualizado
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException("No se encontró el usuario al actualizar la clave.")));
    }

    private Mono<Void> invalidarCodigosPendientes(Long usuarioId) {
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/recuperacion_claves")
                        .queryParam("usuario_id", "eq." + usuarioId)
                        .queryParam("usado", "eq.false")
                        .build())
                .header("Prefer", "return=minimal")
                .bodyValue(Map.of("usado", true))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "invalidar códigos anteriores"))
                .bodyToMono(Void.class);
    }

    private Mono<Void> marcarCodigoUsado(Long codigoId) {
        return supabaseWebClient.patch()
                .uri(uriBuilder -> uriBuilder.path("/rest/v1/recuperacion_claves")
                        .queryParam("id", "eq." + codigoId)
                        .queryParam("usado", "eq.false")
                        .build())
                .header("Prefer", "return=minimal")
                .bodyValue(Map.of("usado", true))
                .retrieve()
                .onStatus(HttpStatusCode::isError, response -> errorSupabase(response, "invalidar código no enviado"))
                .bodyToMono(Void.class);
    }

    private Mono<Map<String, Object>> respuestaGenerica() {
        return Mono.just(Map.of("ok", true, "message", GENERIC_REQUEST_MESSAGE));
    }

    private Mono<? extends Throwable> errorSupabase(ClientResponse response, String operacion) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(body -> {
                    Matcher matcher = SUPABASE_ERROR_CODE_PATTERN.matcher(body);
                    String codigoError = matcher.find() ? matcher.group(1) : "desconocido";
                    log.error("Error de Supabase al {}: status={}, código={}",
                            operacion, response.statusCode().value(), codigoError);
                    return new IllegalStateException("No se pudo completar la operación de recuperación.");
                });
    }

    private String normalizarIdentificador(String identificador) {
        return identificador == null ? "" : identificador.trim();
    }

    private record UsuarioRecuperacion(Long id, String usuario, String correo, Boolean activo) {
    }

    private record CodigoRecuperacion(
            Long id,
            @JsonProperty("codigo_hash") String codigoHash,
            Integer intentos
    ) {
    }

    private record IdRow(Long id) {
    }
}
