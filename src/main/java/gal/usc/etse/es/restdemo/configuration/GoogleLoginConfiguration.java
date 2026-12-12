package gal.usc.etse.es.restdemo.configuration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "benchmarks.google.enabled", havingValue = "true")
public class GoogleLoginConfiguration {
    private static final String PENDING_LOGIN = GoogleLoginConfiguration.class.getName() + ".pending";
    private static final Duration PENDING_TTL = Duration.ofMinutes(10);

    @Bean
    ClientRegistrationRepository googleClient(@Value("${GOOGLE_CLIENT_ID}") String clientId,
                                              @Value("${GOOGLE_CLIENT_SECRET}") String clientSecret) {
        return new InMemoryClientRegistrationRepository(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId).clientSecret(clientSecret).scope("openid").build());
    }

    public void configure(HttpSecurity http) throws Exception {
        http.oauth2Login(oauth -> oauth
                .successHandler((request, response, authentication) -> {
                    OidcUser identity = (OidcUser) authentication.getPrincipal();
                    rememberVerifiedLogin(request, identity.getSubject());
                    response.sendRedirect("/?google=verified");
                })
                .failureHandler((request, response, error) -> {
                    clearPending(request);
                    response.sendRedirect("/?google=failed");
                }));
    }

    static void rememberVerifiedLogin(HttpServletRequest request, String subject) {
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        session.setMaxInactiveInterval(Math.toIntExact(PENDING_TTL.toSeconds()));
        session.setAttribute(PENDING_LOGIN, new VerifiedLogin(subject, UUID.randomUUID().toString(),
                Instant.now().plus(PENDING_TTL)));
    }

    public static Optional<VerifiedLogin> pending(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(PENDING_LOGIN) instanceof VerifiedLogin login) {
            if (Instant.now().isBefore(login.expiresAt())) return Optional.of(login);
            session.removeAttribute(PENDING_LOGIN);
        }
        return Optional.empty();
    }

    public static void clearPending(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) session.removeAttribute(PENDING_LOGIN);
    }

    public record VerifiedLogin(String subject, String flowToken, Instant expiresAt) { }
}
