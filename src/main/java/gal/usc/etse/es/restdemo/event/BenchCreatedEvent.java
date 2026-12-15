package gal.usc.etse.es.restdemo.event;

/**
 * Se dio de alta un banco. Los eventos son records inmutables nombrados en pasado
 * (hechos ya ocurridos) y solo llevan datos públicos: viajan tal cual por SSE.
 */
public record BenchCreatedEvent(Long benchID, String type, String userID) {}
