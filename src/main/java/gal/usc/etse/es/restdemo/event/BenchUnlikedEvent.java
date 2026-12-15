package gal.usc.etse.es.restdemo.event;

/** Un usuario quitó su "me gusta" a un banco (solo si existía). 'likes' es el contador resultante. */
public record BenchUnlikedEvent(Long benchID, int likes, String userID) {}
