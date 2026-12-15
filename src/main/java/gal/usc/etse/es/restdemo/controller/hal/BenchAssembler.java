package gal.usc.etse.es.restdemo.controller.hal;

import gal.usc.etse.es.restdemo.controller.BenchController;
import gal.usc.etse.es.restdemo.controller.BenchShadeController;
import gal.usc.etse.es.restdemo.controller.PhotoController;
import gal.usc.etse.es.restdemo.controller.UserController;
import gal.usc.etse.es.restdemo.controller.ValoracionController;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchV2;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import org.jspecify.annotations.Nullable;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static gal.usc.etse.es.restdemo.controller.hal.HalModels.on;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Banco -> EntityModel HAL. Enlaces (_links):
 * <ul>
 *   <li>self, collection (/benches)</li>
 *   <li>reviews (/valoraciones?benchId=), shade (/benches/{id}/shade)</li>
 *   <li>like y favorite (/benches/{id}/like|favorite: PUT marca, DELETE desmarca; requieren JWT)</li>
 *   <li>photo (metadatos) e image (binario) de su foto, owner (/users/{owner})</li>
 * </ul>
 * Los enlaces se generan con methodOn sobre los controladores, así que si cambia una ruta el
 * enlace cambia con ella. Se ofrecen aunque quien pregunta no pueda usarlos (like sin cuenta):
 * la autorización la decide la API al seguir el enlace.
 */
@Component
public class BenchAssembler implements RepresentationModelAssembler<Bench, EntityModel<Bench>> {
    @Override
    public EntityModel<Bench> toModel(Bench bench) {
        return EntityModel.of(bench, links(bench.benchID(), bench.photo(), bench.owner()));
    }

    /** La versión 2.0 de la API tiene los mismos enlaces que la 1.0. */
    public EntityModel<BenchV2> toModel(BenchV2 bench) {
        return EntityModel.of(bench, links(bench.benchID(), bench.photo(), bench.owner()));
    }

    private static List<Link> links(Long id, @Nullable Photo photo, @Nullable String owner) {
        List<Link> links = new ArrayList<>();
        links.add(linkTo(on(() -> methodOn(BenchController.class).get(id))).withSelfRel());
        links.add(linkTo(BenchController.class).withRel(IanaLinkRelations.COLLECTION));
        links.add(Link.of(linkTo(ValoracionController.class).toUriComponentsBuilder()
                .queryParam("benchId", id).build().toUriString(), "reviews"));
        links.add(linkTo(on(() -> methodOn(BenchShadeController.class).shade(id, null, null, null))).withRel("shade"));
        links.add(linkTo(on(() -> methodOn(BenchController.class).like(id, null))).withRel("like"));
        links.add(linkTo(on(() -> methodOn(BenchController.class).addFavorite(id, null))).withRel("favorite"));
        if (photo != null && photo.photoID() != null) {
            links.add(linkTo(on(() -> methodOn(PhotoController.class).get(photo.photoID()))).withRel("photo"));
            links.add(linkTo(on(() -> methodOn(PhotoController.class).getImage(photo.photoID()))).withRel("image"));
        }
        if (owner != null) {
            links.add(linkTo(methodOn(UserController.class).get(owner, null)).withRel("owner"));
        }
        return links;
    }
}
