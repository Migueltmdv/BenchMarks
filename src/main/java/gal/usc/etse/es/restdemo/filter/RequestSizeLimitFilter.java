package gal.usc.etse.es.restdemo.filter;

import gal.usc.etse.es.restdemo.controller.ProblemDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Rechaza con 413 las peticiones cuyo cuerpo supera benchmarks.max-request-size.
 * - Con Content-Length se rechaza antes de leer nada.
 * - Sin él (Transfer-Encoding: chunked) se lee el cuerpo hasta el límite y se corta en cuanto
 *   se supera; así no basta con omitir la cabecera para saltarse el límite. El cuerpo leído se
 *   vuelve a ofrecer a Spring MVC con CachedBodyRequest.
 * - Multipart y formularios se dejan al contenedor y a Spring (spring.servlet.multipart.*), que
 *   tienen sus propios límites y necesitan leer el stream original.
 * Protege sobre todo POST /photos, que recibe la imagen en Base64 dentro de un JSON y no está
 * cubierto por los límites de multipart.
 * El orden alto hace que se ejecute antes que la cadena de Spring Security y que cualquier
 * componente que lea el cuerpo.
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
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > maxBytes) {
            reject(request, response);
            return;
        }

        // Sin cuerpo declarado o con un tipo que parsea el contenedor: no se consume el stream.
        if (declaredLength == 0 || !mayHaveBody(request) || isContainerParsedBody(request)) {
            chain.doFilter(request, response);
            return;
        }

        byte[] body = readAtMost(request.getInputStream(), maxBytes);
        if (body == null) {
            reject(request, response);
            return;
        }

        chain.doFilter(new CachedBodyRequest(request, body), response);
    }

    // Solo estos métodos pueden llevar cuerpo en esta API.
    private static boolean mayHaveBody(HttpServletRequest request) {
        return switch (request.getMethod()) {
            case "POST", "PUT", "PATCH", "DELETE" -> true;
            default -> false;
        };
    }

    // Multipart y formularios se leen desde el request original (getParts/getParameter),
    // así que se dejan a los límites del contenedor y de Spring.
    private static boolean isContainerParsedBody(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType == null) return false;
        String value = contentType.toLowerCase(Locale.ROOT);
        return value.startsWith("multipart/") || value.startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE);
    }

    // Devuelve null si el cuerpo supera el límite.
    private static byte[] readAtMost(InputStream input, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(limit, 8192));
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ProblemDetails.write(request, response, mapper, ProblemDetails.of(HttpStatus.CONTENT_TOO_LARGE, "too-large",
                "A petición é demasiado grande (máximo " + (maxBytes / (1024 * 1024)) + " MB)"));
    }

    // Petición con el cuerpo ya leído en memoria, para que Spring MVC pueda volver a leerlo.
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            return new ByteArrayServletInputStream(body);
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), charset()));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        private Charset charset() {
            String encoding = getCharacterEncoding();
            return encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
        }
    }

    private static final class ByteArrayServletInputStream extends ServletInputStream {
        private final ByteArrayInputStream input;

        private ByteArrayServletInputStream(byte[] body) {
            this.input = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return input.read();
        }

        @Override
        public int read(@NonNull byte[] bytes, int offset, int length) {
            return input.read(bytes, offset, length);
        }

        @Override
        public boolean isFinished() {
            return input.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException("Lectura asíncrona non soportada");
        }
    }
}
