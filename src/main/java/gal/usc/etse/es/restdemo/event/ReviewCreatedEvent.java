package gal.usc.etse.es.restdemo.event;

/** Se creó una valoración. 'userID' es su autor. */
public record ReviewCreatedEvent(Long benchID, Long reviewId, Integer mark, String userID) implements ReviewEvent {}
