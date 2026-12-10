package gal.usc.etse.es.restdemo.filter;

import gal.usc.etse.es.restdemo.controller.ErrorController;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;

/**
 * Rechaza con 413 las peticiones cuyo Content-Length supera el límite antes de
 * leer el cuerpo. Protege sobre todo POST /photos, que recibe la imagen en Base64
 * dentro de un JSON y no está cubierto por los límites de multipart.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestSizeLimitFilter extends OncePerRequestFilter {
    private final JsonMapper mapper;
    private final long maxBytes;

    public RequestSizeLimitFilter(JsonMapper mapper, @Value("${benchmarks.max-request-size:4MB}") DataSize maxSize) {
        this.mapper = mapper;
        this.maxBytes = maxSize.toBytes();
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        if (request.getContentLengthLong() > maxBytes) {
            ProblemDetail problem = ErrorController.problem(HttpStatus.CONTENT_TOO_LARGE, "too-large",
                    "A petición é demasiado grande (máximo " + (maxBytes / (1024 * 1024)) + " MB)");
            problem.setInstance(URI.create(request.getRequestURI()));
            response.setStatus(HttpStatus.CONTENT_TOO_LARGE.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), problem);
            return;
        }
        chain.doFilter(request, response);
    }
}
