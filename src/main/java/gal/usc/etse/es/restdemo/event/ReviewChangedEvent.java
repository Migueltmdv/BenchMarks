package gal.usc.etse.es.restdemo.event;

/** Se modificó una valoración (PATCH). 'userID' es quien la editó (el autor o un ADMIN). */
public record ReviewChangedEvent(Long benchID, Long reviewId, Integer mark, String userID) implements ReviewEvent {}
