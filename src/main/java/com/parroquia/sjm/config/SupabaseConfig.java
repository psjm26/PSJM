package com.parroquia.sjm.config;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Pattern;

@Configuration
public class SupabaseConfig {
    private static final Pattern SERVICE_ROLE_CLAIM =
            Pattern.compile("\"role\"\\s*:\\s*\"service_role\"");

    @Value("${supabase.url}")
    private String supabaseUrl;

    @Value("${supabase.key}")
    private String supabaseKey;

    @Bean
    public WebClient supabaseWebClient(WebClient.Builder builder) {
        String apiKey = supabaseKey == null ? "" : supabaseKey.trim();
        if (!esClaveDeServidor(apiKey)) {
            throw new IllegalStateException(
                    "SUPABASE_KEY debe ser una clave sb_secret_ o la clave legacy service_role.");
        }

        // Validación de la URL: si la variable de entorno SUPABASE_URL es inválida
        // (no empieza con http), se usa el valor por defecto para evitar
        // errores de resolución DNS como "Failed to resolve 'sb_publishable...'".
        String urlFinal = supabaseUrl;
        if (supabaseUrl == null || !supabaseUrl.startsWith("http")) {
            urlFinal = "https://vlgcxbndrffbrhwzczkw.supabase.co";
            System.err.println("[SupabaseConfig] SUPABASE_URL inválido (" + supabaseUrl + "). Usando default: " + urlFinal);
        }

        // Configure a small connection pool and sensible timeouts to avoid resource exhaustion
        ConnectionProvider provider = ConnectionProvider.builder("supabasePool")
                .maxConnections(10)
                .pendingAcquireTimeout(Duration.ofSeconds(2))
                .build();

        HttpClient httpClient = HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5000)
                .responseTimeout(Duration.ofSeconds(15))
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(15))
                        .addHandlerLast(new WriteTimeoutHandler(15)));

        WebClient.Builder supabaseBuilder = builder
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .baseUrl(urlFinal)
                .defaultHeader("apikey", apiKey);

        // Las claves sb_secret_* no son JWT y no deben enviarse como Bearer.
        // Las claves legacy anon/service_role sí son JWT y requieren Authorization.
        if (apiKey.startsWith("eyJ")) {
            supabaseBuilder.defaultHeader("Authorization", "Bearer " + apiKey);
        }

        return supabaseBuilder.build();
    }

    private boolean esClaveDeServidor(String apiKey) {
        if (apiKey.startsWith("sb_secret_")) {
            return true;
        }
        if (!apiKey.startsWith("eyJ")) {
            return false;
        }

        String[] partes = apiKey.split("\\.");
        if (partes.length < 2) {
            return false;
        }

        try {
            String claims = new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8);
            return SERVICE_ROLE_CLAIM.matcher(claims).find();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}

