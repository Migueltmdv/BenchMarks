package gal.usc.etse.es.restdemo.controller.hal;

import org.springframework.data.domain.Page;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.PagedModel;
import org.springframework.hateoas.RepresentationModel;
import org.springframework.hateoas.server.core.EmbeddedWrappers;
import org.springframework.util.function.ThrowingSupplier;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.function.Function;

/**
 * Utilidades para construir las colecciones HAL (application/hal+json).
 * - page(...) convierte una Page de Spring Data en un PagedModel: los elementos van en
 *   _embedded.<rel> (el nombre lo da @Relation(collectionRelation) del DTO), los datos de
 *   paginación en "page" y los enlaces de navegación en _links.
 * - Los enlaces de navegación se construyen a partir de la URL de la petición actual,
 *   cambiando solo el parámetro page: se conservan los filtros, el tamaño y el sort tal
 *   como los envió el cliente (p. ej. sort=-likes). first y last solo aparecen si hay
 *   más de una página, prev si no estamos en la primera y next si no estamos en la última.
 * - Una colección vacía mantiene _embedded.<rel> = [] para que el cliente no tenga que
 *   distinguir entre "sin elementos" y "sin _embedded".
 */
public final class HalModels {
    private static final EmbeddedWrappers WRAPPERS = new EmbeddedWrappers(false);

    private HalModels() { }

    public static <T, M extends RepresentationModel<?>> PagedModel<M> page(Page<T> page, Function<T, M> toModel,
                                                                           Class<?> contentType) {
        List<M> content = page.getContent().stream().map(toModel).toList();
        var metadata = new PagedModel.PageMetadata(page.getSize(), page.getNumber(), page.getTotalElements(), page.getTotalPages());
        PagedModel<M> model = content.isEmpty() ? emptyPage(metadata, contentType) : PagedModel.of(content, metadata);
        model.add(Link.of(currentRequest()).withSelfRel());
        if (page.getTotalPages() > 1) {
            model.add(pageLink(0, IanaLinkRelations.FIRST.value()));
        }
        if (page.hasPrevious()) {
            model.add(pageLink(page.getNumber() - 1, IanaLinkRelations.PREV.value()));
        }
        if (page.hasNext()) {
            model.add(pageLink(page.getNumber() + 1, IanaLinkRelations.NEXT.value()));
        }
        if (page.getTotalPages() > 1) {
            model.add(pageLink(page.getTotalPages() - 1, IanaLinkRelations.LAST.value()));
        }
        return model;
    }

    /** Colección sin paginar: _embedded.<rel> (vacío si no hay elementos) y enlace self. */
    public static <M extends RepresentationModel<?>> CollectionModel<M> collection(List<M> content, Class<?> contentType) {
        CollectionModel<M> model = content.isEmpty() ? emptyCollection(contentType) : CollectionModel.of(content);
        return model.add(Link.of(currentRequest()).withSelfRel());
    }

    /** URL de la petición actual con un parámetro de consulta cambiado (p. ej. cursor=42). */
    public static String currentRequestWith(String parameter, Object value) {
        return ServletUriComponentsBuilder.fromCurrentRequest().replaceQueryParam(parameter, value).build().toUriString();
    }

    /**
     * Ejecuta una invocación de WebMvcLinkBuilder.methodOn(...). El proxy de methodOn no
     * ejecuta el método (solo lo registra), pero los métodos de los controladores declaran
     * excepciones comprobadas (BenchNotFoundException...), así que se envuelven aquí.
     */
    public static Object on(ThrowingSupplier<?> invocation) {
        return invocation.get();
    }

    private static Link pageLink(int page, String rel) {
        return Link.of(currentRequestWith("page", page), rel);
    }

    private static String currentRequest() {
        return ServletUriComponentsBuilder.fromCurrentRequest().build().toUriString();
    }

    @SuppressWarnings("unchecked")
    private static <M> PagedModel<M> emptyPage(PagedModel.PageMetadata metadata, Class<?> contentType) {
        return (PagedModel<M>) PagedModel.of(List.of(WRAPPERS.emptyCollectionOf(contentType)), metadata);
    }

    @SuppressWarnings("unchecked")
    private static <M> CollectionModel<M> emptyCollection(Class<?> contentType) {
        return (CollectionModel<M>) CollectionModel.of(List.of(WRAPPERS.emptyCollectionOf(contentType)));
    }
}
