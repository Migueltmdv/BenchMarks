package gal.usc.etse.es.restdemo.controller.hal;

import gal.usc.etse.es.restdemo.controller.PhotoController;
import gal.usc.etse.es.restdemo.controller.UserController;
import gal.usc.etse.es.restdemo.model.dto.Photo;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import static gal.usc.etse.es.restdemo.controller.hal.HalModels.on;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/** Foto -> EntityModel HAL. Enlaces: self, collection (/photos), image (binario) y uploader. */
@Component
public class PhotoAssembler implements RepresentationModelAssembler<Photo, EntityModel<Photo>> {
    @Override
    public EntityModel<Photo> toModel(Photo photo) {
        EntityModel<Photo> model = EntityModel.of(photo,
                linkTo(on(() -> methodOn(PhotoController.class).get(photo.photoID()))).withSelfRel(),
                linkTo(PhotoController.class).withRel(IanaLinkRelations.COLLECTION),
                linkTo(on(() -> methodOn(PhotoController.class).getImage(photo.photoID()))).withRel("image"));
        if (photo.uploader() != null) {
            model.add(linkTo(methodOn(UserController.class).get(photo.uploader(), null)).withRel("uploader"));
        }
        return model;
    }
}
