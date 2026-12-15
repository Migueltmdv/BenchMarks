package gal.usc.etse.es.restdemo.configuration;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.KeyPair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Comprueba la carga del almacén de claves que firma los JWT. Debe leerse como stream:
 * dentro del jar ejecutable el recurso no es un fichero y {@code ResourceUtils.getFile}
 * fallaba al arrancar con {@code java -jar}.
 */
class AuthenticationConfigurationTest {

    private static AuthenticationConfiguration configuration(String location, String password) {
        AuthenticationConfiguration configuration = new AuthenticationConfiguration();
        ReflectionTestUtils.setField(configuration, "ksLocation", location);
        ReflectionTestUtils.setField(configuration, "ksPassword", password);
        ReflectionTestUtils.setField(configuration, "keyPassword", password);
        ReflectionTestUtils.setField(configuration, "keyName", "jwt");
        return configuration;
    }

    @Test
    void cargaOKeystoreDunRecursoQueNonEUnFicheiro() throws Exception {
        byte[] keystore = new ClassPathResource("keys.p12").getContentAsByteArray();
        // Imita un recurso dentro de un jar: getFile() lanza excepción y solo hay stream.
        DefaultResourceLoader jarLikeLoader = new DefaultResourceLoader() {
            @Override
            public Resource getResource(String location) {
                return new ByteArrayResource(keystore);
            }
        };

        KeyPair keys = configuration("classpath:keys.p12", "123456789").jwtSignatureKeys(jarLikeLoader);

        assertThat(keys.getPrivate()).isNotNull();
        assertThat(keys.getPublic()).isNotNull();
    }

    @Test
    void unContrasinalIncorrectoDaUnErroClaro() {
        assertThatThrownBy(() -> configuration("classpath:keys.p12", "mal").jwtSignatureKeys(new DefaultResourceLoader()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("classpath:keys.p12");
    }
}
