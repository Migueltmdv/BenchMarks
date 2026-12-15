package gal.usc.etse.es.restdemo.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.io.InputStream;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PrivateKey;

/**
 * Beans base de la autenticación:
 * - PasswordEncoder delegante: admite varios formatos de hash ({bcrypt}, {noop}...) por prefijo.
 * - AuthenticationManager: valida usuario y contraseña contra UserDetailsService.
 * - KeyPair para firmar y verificar los JWT, leído de un almacén PKCS12 (el algoritmo lo fija
 *   el almacén: RSA, Ed25519...). Se lee como stream para que funcione igual desde el classpath
 *   dentro del jar que desde un fichero externo (file:/ruta/keys.p12).
 */
@Configuration
@EnableResilientMethods // activa @Retryable y @ConcurrencyLimit en toda la aplicación (AuthenticationService.login y shade/OpenMeteoClient)
public class AuthenticationConfiguration {
    @Value("${keystore.location:classpath:keys.p12}")
    private String ksLocation;
    @Value("${keystore.password:123456789}")
    private String ksPassword;
    @Value("${keystore.private.password:123456789}")
    private String keyPassword;
    @Value("${keystore.private.name:jwt}")
    private String keyName;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider authenticationProvider = new DaoAuthenticationProvider(userDetailsService);
        authenticationProvider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(authenticationProvider);
    }

    @Bean
    public KeyPair jwtSignatureKeys(ResourceLoader resourceLoader) {
        try (InputStream keystore = resourceLoader.getResource(ksLocation).getInputStream()) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(keystore, ksPassword.toCharArray());

            if (ks.getCertificate(keyName) == null) {
                throw new IllegalStateException("O almacén de claves non contén a clave '" + keyName + "'");
            }
            return new KeyPair(ks.getCertificate(keyName).getPublicKey(), (PrivateKey) ks.getKey(keyName, keyPassword.toCharArray()));
        } catch (Exception e) {
            throw new IllegalStateException("Non se puido cargar o almacén de claves JWT de " + ksLocation, e);
        }
    }
}
