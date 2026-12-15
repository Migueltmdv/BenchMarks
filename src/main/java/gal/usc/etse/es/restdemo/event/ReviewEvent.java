package gal.usc.etse.es.restdemo.event;

/**
 * Cualquier cambio en las valoraciones de un banco. RatingUpdater escucha este
 * tipo común para recalcular la media sin importar qué cambió.
 */
public sealed interface ReviewEvent permits ReviewCreatedEvent, ReviewChangedEvent, ReviewDeletedEvent {
    Long benchID();
    Long reviewId();
    String userID();
}
