package gal.usc.etse.es.restdemo.event;

/** Se borró una valoración. 'userID' es quien la borró (el autor o un ADMIN). */
public record ReviewDeletedEvent(Long benchID, Long reviewId, String userID) implements ReviewEvent {}
