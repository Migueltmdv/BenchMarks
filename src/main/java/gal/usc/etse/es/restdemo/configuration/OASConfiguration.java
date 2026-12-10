package gal.usc.etse.es.restdemo.configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.security.SecuritySchemes;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

/**
 * Metadatos de OpenAPI: título, descripción y servidores.
 * Declara el esquema de seguridad 'jwt' (Bearer) para que Swagger pueda
 * autenticarse y probar los endpoints protegidos. Los endpoints públicos
 * (login, registro, refresh, imágenes...) lo anulan con @SecurityRequirements.
 */
@Configuration
@SecuritySchemes({
        @SecurityScheme(
                type = SecuritySchemeType.HTTP,
                name = "jwt",
                description = "JWT obtido en POST /auth/login (cabeceira Authorization: Bearer <token>)",
                in = SecuritySchemeIn.HEADER,
                paramName = HttpHeaders.AUTHORIZATION,
                scheme = "bearer",
                bearerFormat = "JWT"
        )
})

@OpenAPIDefinition(
        info = @Info(
                title = "BenchMarks API",
                description = """
                        API REST de BenchMarks para descubrir, valorar e gardar bancos públicos.
                        Os erros responden sempre co formato Problem Details (RFC 9457).
                        """,
                summary = "Bancos públicos, valoracións, fotos, listas e perfís de usuario",
                contact = @Contact(name = "Equipo BenchMarks · Enxeñaría de Servizos (USC)"),
                version = "1.0.0"
        ),
        servers = {
                @Server(
                        url = "/",
                        description = "Este servidor"
                ),
                @Server(
                        url = "http://localhost:18080",
                        description = "Desenvolvemento local"
                )
        },
        security = {
                @SecurityRequirement(
                        name = "jwt"
                )
        }
)
public class OASConfiguration {
}
