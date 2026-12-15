package gal.usc.etse.es.restdemo.event;

/** Un usuario dio "me gusta" a un banco (solo si el like es nuevo). 'likes' es el contador resultante. */
public record BenchLikedEvent(Long benchID, int likes, String userID) {}
