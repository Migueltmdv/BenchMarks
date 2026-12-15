package gal.usc.etse.es.restdemo.controller.hal;

import gal.usc.etse.es.restdemo.controller.UserController;
import gal.usc.etse.es.restdemo.controller.UserProfileController;
import gal.usc.etse.es.restdemo.controller.ValoracionController;
import gal.usc.etse.es.restdemo.model.dto.User;
import gal.usc.etse.es.restdemo.model.dto.UserSummary;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Usuario (completo o resumen público) -> EntityModel HAL. Enlaces: self (/users/{id}),
 * collection (/users), profile (/users/{id}/profile), reviews (/valoraciones?userId=)
 * y avatar (/users/{id}/avatar, solo si el resumen indica que tiene foto).
 */
@Component
public class UserAssembler implements RepresentationModelAssembler<User, EntityModel<User>> {
    @Override
    public EntityModel<User> toModel(User user) {
        return EntityModel.of(user, links(user.userID()));
    }

    public EntityModel<UserSummary> toModel(UserSummary user) {
        EntityModel<UserSummary> model = EntityModel.of(user, links(user.userID()));
        if (user.hasAvatar()) {
            model.add(linkTo(methodOn(UserProfileController.class).avatar(user.userID())).withRel("avatar"));
        }
        return model;
    }

    private static List<Link> links(String userId) {
        List<Link> links = new ArrayList<>();
        links.add(linkTo(methodOn(UserController.class).get(userId, null)).withSelfRel());
        links.add(linkTo(UserController.class).withRel(IanaLinkRelations.COLLECTION));
        links.add(linkTo(UserProfileController.class).slash(userId).slash("profile").withRel("profile"));
        links.add(Link.of(linkTo(ValoracionController.class).toUriComponentsBuilder()
                .queryParam("userId", userId).build().toUriString(), "reviews"));
        return links;
    }
}
