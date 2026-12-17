package com.parroquia.sjm.config;

import com.parroquia.sjm.service.TokenService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WebSecurityConfigTest {

    @Test
    void debePermitirSoloEndpointsPublicosBasicos() {
        assertTrue(WebSecurityConfig.isPublicPath("/api/v1/psjm/health"));
        assertTrue(WebSecurityConfig.isPublicPath("/api/v1/psjm/usuarios/login"));
        assertTrue(WebSecurityConfig.isPublicPath("/api/v1/psjm/usuarios/registrar"));
        assertTrue(WebSecurityConfig.isPublicPath("/api/v1/psjm/usuarios/solicitar-recuperacion"));
        assertTrue(WebSecurityConfig.isPublicPath("/api/v1/psjm/usuarios/restablecer-clave"));

        assertFalse(WebSecurityConfig.isPublicPath("/api/v1/psjm/consultar/tabla"));
        assertFalse(WebSecurityConfig.isPublicPath("/api/v1/psjm/guardar/sacramento"));
        assertFalse(WebSecurityConfig.isPublicPath("/api/v1/psjm/eliminar/misa"));
    }

    @Test
    void debeGenerarYValidarTokenJwt() {
        TokenService tokenService = new TokenService("parroquia-sjm-jwt-secret-test-1234567890");

        String token = tokenService.createToken("admin", "Párroco");

        assertNotNull(token);
        assertEquals("admin", tokenService.validar(token).orElseThrow());
        assertEquals("Párroco", tokenService.validarToken(token).orElseThrow().cargo());
    }
}
