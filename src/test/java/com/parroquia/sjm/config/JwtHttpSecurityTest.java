package com.parroquia.sjm.config;

import com.parroquia.sjm.service.TokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@TestPropertySource(properties = "supabase.key=sb_secret_test")
class JwtHttpSecurityTest {

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private TokenService tokenService;

    @Test
    void rechazaPeticionProtegidaSinToken() {
        webTestClient.get()
                .uri("/api/v1/psjm/consultar/tabla?tabla=horario")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rechazaTokenInvalido() {
        webTestClient.get()
                .uri("/api/v1/psjm/consultar/tabla?tabla=horario")
                .header(HttpHeaders.AUTHORIZATION, "Bearer token-invalido")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void aceptaTokenValidoConCargoPermitido() {
        String token = tokenService.createToken("admin", "Párroco");

        webTestClient.get()
                .uri("/api/v1/psjm/consultar/tabla?tabla=horario")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
            .expectStatus().value(status -> assertNotEquals(HttpStatus.UNAUTHORIZED.value(), status))
            .expectBody()
            .consumeWith(response -> assertTrue(
                response.getResponseBody() != null && response.getResponseBody().length > 0,
                "La petición autenticada debe continuar hasta el controlador y producir una respuesta"));
    }
}
