package gal.usc.etse.es.restdemo.controller.hal;

import gal.usc.etse.es.restdemo.controller.BenchListController;
import gal.usc.etse.es.restdemo.controller.UserController;
import gal.usc.etse.es.restdemo.model.dto.BenchListView;
import gal.usc.etse.es.restdemo.service.BenchListService;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.IanaLinkRelations;
import org.springframework.hateoas.Link;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.stereotype.Component;

import java.util.List;

import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.linkTo;
import static org.springframework.hateoas.server.mvc.WebMvcLinkBuilder.methodOn;

/**
 * Lista de bancos -> EntityModel HAL. Enlaces: self (/bench-lists/{id}), collection
 * (/bench-lists/page), map (/bench-lists/{id}/map, GeoJSON o KML), members
 * (/bench-lists/{id}/members) y owner (/users/{propietaria}).
 */
@Component
public class BenchListAssembler implements RepresentationModelAssembler<BenchListView, EntityModel<BenchListView>> {
    @Override
    public EntityModel<BenchListView> toModel(BenchListView list) {
        return EntityModel.of(list, links(list));
    }

    /** Entrada de una página de listas: mismos enlaces que la lista que contiene. */
    public EntityModel<BenchListService.ListEntry> toModel(BenchListService.ListEntry entry) {
        return EntityModel.of(entry, links(entry.list()));
    }

    private static List<Link> links(BenchListView list) {
        return List.of(
                linkTo(BenchListController.class).slash(list.id()).withSelfRel(),
                linkTo(BenchListController.class).slash("page").withRel(IanaLinkRelations.COLLECTION),
                linkTo(BenchListController.class).slash(list.id()).slash("map").withRel("map"),
                linkTo(BenchListController.class).slash(list.id()).slash("members").withRel("members"),
                linkTo(methodOn(UserController.class).get(list.ownerId(), null)).withRel("owner"));
    }
}
