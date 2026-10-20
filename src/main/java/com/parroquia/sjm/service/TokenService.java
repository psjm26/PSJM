package com.parroquia.sjm.service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TokenService {
    private static final Duration TOKEN_TTL = Duration.ofDays(186);

    private final SecretKey signingKey;

    private final Map<String, String> usuariosPorToken = new ConcurrentHashMap<>();
    private final Map<String, Instant> expiracionPorToken = new ConcurrentHashMap<>();

    public TokenService(@Value("${app.jwt.secret}") String secret) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalArgumentException(
                    "JWT_SECRET debe tener al menos 32 bytes (256 bits) para usar HS256. "
                            + "Genera una clave nueva y configura la variable de entorno antes de iniciar el backend.");
        }
        this.signingKey = Keys.hmacShaKeyFor(secretBytes);
    }

    public String createToken(String usuario) {
        return createToken(usuario, "");
    }

    public String createToken(String usuario, String cargo) {
        String token = Jwts.builder()
                .setSubject(usuario)
                .claim("cargo", cargo == null ? "" : cargo)
                .setIssuedAt(java.util.Date.from(Instant.now()))
                .setExpiration(java.util.Date.from(Instant.now().plus(TOKEN_TTL)))
                .signWith(signingKey)
                .compact();

        usuariosPorToken.put(token, usuario);
        expiracionPorToken.put(token, Instant.now().plus(TOKEN_TTL));
        return token;
    }

    public Optional<String> validar(String token) {
        return validarToken(token).map(TokenClaims::usuario);
    }

    public Optional<TokenClaims> validarToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }

        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(signingKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();

            String usuario = claims.getSubject();
            if (usuario == null || usuario.isBlank()) {
                invalidar(token);
                return Optional.empty();
            }

            Instant expiracion = claims.getExpiration().toInstant();
            if (Instant.now().isAfter(expiracion)) {
                invalidar(token);
                return Optional.empty();
            }

            String cargo = claims.get("cargo", String.class);
            usuariosPorToken.put(token, usuario);
            expiracionPorToken.put(token, expiracion);
            return Optional.of(new TokenClaims(usuario, cargo == null ? "" : cargo));
        } catch (Exception e) {
            invalidar(token);
            return Optional.empty();
        }
    }

    public record TokenClaims(String usuario, String cargo) {
    }

    public void invalidar(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        usuariosPorToken.remove(token);
        expiracionPorToken.remove(token);
    }
}
