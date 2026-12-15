package gal.usc.etse.es.restdemo.configuration;

import gal.usc.etse.es.restdemo.annotation.OptionalAuthentication;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.info.License;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.security.SecuritySchemes;
import io.swagger.v3.oas.annotations.servers.Server;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

import java.util.List;

/**
 * Metadatos de OpenAPI (título, descripción, licencia y servidores) y esquemas de seguridad:
 * - 'jwt' (Bearer): el requisito por defecto de todas las operaciones.
 * - 'refresh' (cookie HttpOnly RefreshToken): solo lo usan /auth/refresh y /auth/logout.
 * Los endpoints públicos anulan el requisito con @SecurityRequirements vacío y los de seguridad
 * opcional se marcan con @OptionalAuthentication (ver optionalAuthentication()).
 * Los errores de cada operación se documentan en su controlador como application/problem+json.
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
        ),
        @SecurityScheme(
                type = SecuritySchemeType.APIKEY,
                name = "refresh",
                description = "Refresh token (7 días) na cookie HttpOnly RefreshToken, limitada a /auth. "
                        + "Créana POST /auth/login e POST /auth/refresh; úsana /auth/refresh e /auth/logout",
                in = SecuritySchemeIn.COOKIE,
                paramName = "RefreshToken"
        )
})
@OpenAPIDefinition(
        info = @Info(
                title = "BenchMarks API",
                description = """
                        API REST de BenchMarks para descubrir, valorar e gardar bancos públicos.
                        As respostas son HAL (application/hal+json, tamén servidas como application/json):
                        cada recurso leva os seus enlaces en _links e as coleccións van en _embedded.
                        O catálogo (bancos, valoracións, fotos, listas públicas e perfís) pódese consultar sen conta;
                        as escrituras precisan o JWT. GET /benches/{id} ten versión 1.0 (obsoleta) e 2.0
                        (cabeceira API-Version, ?version= ou Accept: application/json;v=2.0).
                        Os erros responden sempre co formato Problem Details (RFC 9457).
                        """,
                summary = "Bancos públicos, valoracións, fotos, listas e perfís de usuario",
                contact = @Contact(name = "Equipo BenchMarks · Enxeñaría de Servizos (USC)"),
                license = @License(
                        name = "Apache 2.0",
                        identifier = "Apache-2.0",
                        url = "https://spdx.org/licenses/Apache-2.0.html"
                ),
                version = "2.0.0"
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
                @io.swagger.v3.oas.annotations.security.SecurityRequirement(
                        name = "jwt"
                )
        }
)
public class OASConfiguration {
    /**
     * Endpoints con @OptionalAuthentication: públicos, pero aceptan el JWT para añadir lo que
     * depende de la cuenta. En OpenAPI, un requisito vacío ({}) significa "sin autenticación"
     * como alternativa al JWT: security: [{}, {jwt: []}]. No se puede expresar con anotaciones.
     */
    @Bean
    public OperationCustomizer optionalAuthentication() {
        return (operation, handlerMethod) -> {
            if (handlerMethod.hasMethodAnnotation(OptionalAuthentication.class)) {
                operation.setSecurity(List.of(new SecurityRequirement(), new SecurityRequirement().addList("jwt")));
            }
            return operation;
        };
    }

    // springdoc añade la cabecera API-Version a las rutas con 'version', pero sin descripción ni ejemplo.
    @Bean
    public OperationCustomizer apiVersionHeader() {
        return (operation, handlerMethod) -> {
            if (operation.getParameters() != null) {
                operation.getParameters().stream()
                        .filter(parameter -> "API-Version".equals(parameter.getName()))
                        .forEach(parameter -> parameter
                                .description("Versión da API (opcional, por defecto 1.0). Tamén vale ?version= ou Accept: application/json;v=")
                                .example("2.0"));
            }
            return operation;
        };
    }
}
