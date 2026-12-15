package gal.usc.etse.es.restdemo.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.temporal.ChronoUnit;

/**
 * Límite específico de un endpoint, más estricto que el límite global.
 * Lo aplica el RateLimitingInterceptor con un cubo propio por cliente
 * (usuario del JWT o IP) y por método: como máximo {@code capacity} peticiones
 * cada {@code duration} {@code unit}, con recarga gradual.
 * Se puede poner en un método o en la clase del controlador (vale para todos
 * sus métodos); la anotación del método tiene prioridad.
 * Los cubos de endpoint se conservan como máximo un día sin uso, así que la
 * ventana no debe superar un día.
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {
    long capacity() default 60;

    long duration() default 1;

    ChronoUnit unit() default ChronoUnit.MINUTES;
}
