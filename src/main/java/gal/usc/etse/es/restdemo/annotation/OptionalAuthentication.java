package gal.usc.etse.es.restdemo.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marca un endpoint público en el que el JWT es opcional: sin token responde con los
 * datos públicos y, con él, añade lo que depende de la cuenta (p. ej. GET /benches?liked=true
 * o la fecha de nacimiento en GET /users/{id} propio).
 * OASConfiguration lo documenta en OpenAPI como seguridad opcional: security: [{}, {jwt: []}].
 * No cambia la autorización (eso lo hacen SecurityConfiguration y @PreAuthorize).
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OptionalAuthentication {
}
