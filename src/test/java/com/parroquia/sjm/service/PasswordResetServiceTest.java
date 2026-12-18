package com.parroquia.sjm.service;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Base64;
import java.util.Map;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PasswordResetServiceTest {

    private final WebClient supabaseWebClient = mock(WebClient.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final PasswordResetService service =
            new PasswordResetService(
                    supabaseWebClient, passwordEncoder, "", "", "Parroquia San Juan Macías");

    @Test
    void solicitarRecuperacionRechazaIdentificadorVacioSinConsultarServicios() {
        StepVerifier.create(service.solicitarRecuperacion("  "))
                .expectErrorSatisfies(error -> {
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertEquals(400, exception.getStatusCode().value());
                })
                .verify();

        verifyNoInteractions(supabaseWebClient, passwordEncoder);
    }

    @Test
    void restablecerClaveRechazaCodigoConFormatoInvalidoSinConsultarServicios() {
        StepVerifier.create(service.restablecerClave("usuario", "123", "claveNueva"))
                .expectErrorSatisfies(error -> {
                    ResponseStatusException exception = (ResponseStatusException) error;
                    assertEquals(400, exception.getStatusCode().value());
                })
                .verify();

        verifyNoInteractions(supabaseWebClient, passwordEncoder);
    }

    @Test
    void construirHtmlCorreoPreservaPorcentajesCssYReemplazaDatosDelCodigo() {
        String html = PasswordResetService.construirHtmlCorreo(
                "usuario-demo", "01234567", 10);

        assertTrue(html.contains("width=\"100%\""));
        assertTrue(html.contains("src=\"cid:LogoSJM.png\""));
        assertTrue(html.contains("src=\"cid:LogoMarcaAgua.png\""));
        assertTrue(html.contains("max-height:0;overflow:visible"));
        assertTrue(html.contains("Su usuario es: <strong style=\"color:#17324d;\">usuario-demo</strong>"));
        assertFalse(html.contains("Continuar recuperación"));
        assertFalse(html.contains("FRONTEND_LOGIN_URL"));
        assertTrue(html.contains("01234567"));
        assertTrue(html.contains("10 minutos"));
        assertFalse(html.contains("{{usuario}}"));
        assertFalse(html.contains("{{codigo}}"));
        assertFalse(html.contains("{{minutos}}"));
    }

    @Test
    void construirHtmlCorreoEscapaElUsuarioAntesDeInsertarloEnElHtml() {
        String html = PasswordResetService.construirHtmlCorreo(
                "<admin&>", "01234567", 10);

        assertTrue(html.contains("&lt;admin&amp;&gt;"));
        assertFalse(html.contains("<admin&>"));
    }

    @Test
    void cargarAdjuntoInlineProduceImagenBase64ConNombreParaBrevo() {
        Map<String, Object> adjunto = PasswordResetService.cargarAdjuntoInline(
                "images/LogoSJM.png", "LogoSJM.png");

        assertEquals("LogoSJM.png", adjunto.get("name"));
        assertTrue(Base64.getDecoder().decode((String) adjunto.get("content")).length > 0);
    }

    @Test
    void construirRemitenteSoportaFormatoConNombreOCorreoSolo() {
        Map<String, String> conNombre = PasswordResetService.construirRemitente(
                "\"Parroquia SJM\" <no-reply@parroquia.org>", "Respaldo");
        assertEquals("Parroquia SJM", conNombre.get("name"));
        assertEquals("no-reply@parroquia.org", conNombre.get("email"));

        Map<String, String> soloCorreo = PasswordResetService.construirRemitente(
                "parroquia@gmail.com", "Parroquia San Juan Macías");
        assertEquals("Parroquia San Juan Macías", soloCorreo.get("name"));
        assertEquals("parroquia@gmail.com", soloCorreo.get("email"));
    }

    @Test
    void resumirCausaCorreoIncluyeLaCausaRealSinExponerCorreoNiCodigo() {
        RuntimeException error = new RuntimeException(
                "MailSendException", new IllegalStateException(
                "Fallo al enviar a persona@example.com con código 12345678 y clave xkeysib-testSecret123"));

        String resumen = PasswordResetService.resumirCausaCorreo(error);

        assertTrue(resumen.contains("IllegalStateException"));
        assertTrue(resumen.contains("Fallo al enviar"));
        assertTrue(resumen.contains("[correo oculto]"));
        assertTrue(resumen.contains("[código oculto]"));
        assertTrue(resumen.contains("[clave Brevo oculta]"));
        assertFalse(resumen.contains("persona@example.com"));
        assertFalse(resumen.contains("12345678"));
        assertFalse(resumen.contains("xkeysib-testSecret123"));
    }

    @Test
    void imagenDeFondoTieneOpacidadMaximaDelVeintePorCiento() throws IOException {
        BufferedImage imagen = ImageIO.read(
                PasswordResetServiceTest.class.getResource("/images/LogoMarcaAgua.png"));
        assertNotNull(imagen);

        int opacidadMaxima = 0;
        for (int y = 0; y < imagen.getHeight(); y++) {
            for (int x = 0; x < imagen.getWidth(); x++) {
                opacidadMaxima = Math.max(opacidadMaxima, imagen.getRGB(x, y) >>> 24);
            }
        }

        assertEquals(51, opacidadMaxima);
    }
}
