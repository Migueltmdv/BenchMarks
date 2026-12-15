package gal.usc.etse.es.restdemo.controller.hal;

import gal.usc.etse.es.restdemo.controller.BenchController;
import gal.usc.etse.es.restdemo.controller.PhotoController;
import gal.usc.etse.es.restdemo.controller.UserController;
import gal.usc.etse.es.restdemo.controller.ValoracionController;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import static gal.usc.etse.es.restdemo.controller.hal.HalModels.on;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Valoración -> EntityModel HAL. Enlaces: self, collection (/valoraciones), bench
 * (banco valorado), author (/users/{id} del autor) e image (foto, si tiene).
 */
@Component
public class ValoracionAssembler implements RepresentationModelAssembler<Valoracion, EntityModel<Valoracion>> {
    @Override
    public EntityModel<Valoracion> toModel(Valoracion review) {
        EntityModel<Valoracion> model = EntityModel.of(review,
                linkTo(on(() -> methodOn(ValoracionController.class).get(review.reviewId()))).withSelfRel(),
                linkTo(ValoracionController.class).withRel(IanaLinkRelations.COLLECTION));
        if (review.benchOfReview() != null && review.benchOfReview().benchID() != null) {
            model.add(linkTo(on(() -> methodOn(BenchController.class).get(review.benchOfReview().benchID()))).withRel("bench"));
        }
        if (review.reviewer() != null) {
            model.add(linkTo(methodOn(UserController.class).get(review.reviewer().userID(), null)).withRel(IanaLinkRelations.AUTHOR));
        }
        if (review.photo() != null && review.photo().photoID() != null) {
            model.add(linkTo(on(() -> methodOn(PhotoController.class).getImage(review.photo().photoID()))).withRel("image"));
        }
        return model;
    }
}
