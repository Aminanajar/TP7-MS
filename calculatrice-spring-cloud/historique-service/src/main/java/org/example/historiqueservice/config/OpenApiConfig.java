package org.example.historiqueservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                // .info(...)  <- garde ici ce que l'ancienne classe avait déjà
                .servers(List.of(
                        new Server().url("/historique-service").description("Via la passerelle"),
                        new Server().url("/").description("Direct")));
    }
}