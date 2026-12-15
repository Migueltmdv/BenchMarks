package gal.usc.etse.es.restdemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.hateoas.config.EnableHypermediaSupport;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import static org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO;

/**
 * Punto de entrada de la aplicación.
 * - HAL (Spring HATEOAS): los controladores devuelven recursos con _links y colecciones en _embedded.
 * - VIA_DTO: si algún adaptador devuelve directamente un Page de Spring Data, se serializa con el
 *   formato estable {content, page} en lugar de exponer la implementación interna de PageImpl.
 * - @EnableAsync activa los listeners @Async de los eventos de dominio y @EnableScheduling las
 *   tareas @Scheduled (reconciliación nocturna de medias, latido SSE, limpieza de tokens).
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)
@EnableHypermediaSupport(type = EnableHypermediaSupport.HypermediaType.HAL)
public class RestDemoApplication {
    static void main(String[] args) {
        SpringApplication.run(RestDemoApplication.class, args);
    }
}
