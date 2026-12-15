package gal.usc.etse.es.restdemo.filter;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Comprueba que el límite de tamaño del cuerpo también se aplica a peticiones
 * {@code chunked}, que no declaran {@code Content-Length}, y que el cuerpo aceptado
 * sigue disponible para el resto de la cadena.
 */
class RequestSizeLimitFilterTest {
    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter(JsonMapper.builder().build(), DataSize.ofBytes(10));

    @Test
    void rechazaUnCuerpoChunkedQueSuperaOLímite() throws Exception {
        MockHttpServletRequest request = chunkedRequest("12345678901");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.doFilter(request, response, (req, res) -> forwarded.set(true));

        assertThat(forwarded.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void deixaPasarUnCuerpoChunkedDentroDoLímiteEConsérvao() throws Exception {
        MockHttpServletRequest request = chunkedRequest("1234567890");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<HttpServletRequest> forwarded = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> forwarded.set((HttpServletRequest) req));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(forwarded.get()).isNotNull();
        assertThat(new String(forwarded.get().getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                .isEqualTo("1234567890");
    }

    // Simula Transfer-Encoding: chunked: hay cuerpo pero no Content-Length.
    private static MockHttpServletRequest chunkedRequest(String body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/photos") {
            @Override
            public int getContentLength() {
                return -1;
            }

            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
