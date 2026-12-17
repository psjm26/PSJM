package com.parroquia.sjm.service;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class UsuarioServiceTest {

    private final WebClient supabaseWebClient = mock(WebClient.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final TokenService tokenService = mock(TokenService.class);
    private final UsuarioService service =
            new UsuarioService(supabaseWebClient, passwordEncoder, tokenService);

    @Test
    void registrarUsuarioRechazaCorreoAusente() {
        Map<String, Object> datos = datosUsuarioValido();

        Map<String, Object> respuesta = service.registrarUsuario(datos).block();

        assertFalse((Boolean) respuesta.get("ok"));
        assertEquals("El correo electrónico es obligatorio", respuesta.get("message"));
        verifyNoInteractions(supabaseWebClient, passwordEncoder, tokenService);
    }

    @Test
    void registrarUsuarioRechazaCorreoInvalido() {
        Map<String, Object> datos = datosUsuarioValido();
        datos.put("correo", "correo-invalido");

        Map<String, Object> respuesta = service.registrarUsuario(datos).block();

        assertFalse((Boolean) respuesta.get("ok"));
        assertEquals("El correo electrónico no es válido", respuesta.get("message"));
        verifyNoInteractions(supabaseWebClient, passwordEncoder, tokenService);
    }

    private Map<String, Object> datosUsuarioValido() {
        Map<String, Object> datos = new HashMap<>();
        datos.put("usuario", "usuario-demo");
        datos.put("clave", "clave123");
        datos.put("nombres", "Nombre");
        datos.put("apellidos", "Apellido");
        datos.put("cargo", "Secretaria");
        return datos;
    }
}
