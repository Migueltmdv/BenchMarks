package gal.usc.etse.es.restdemo.event;

import org.jspecify.annotations.Nullable;

/**
 * Se recalcularon la nota media y el número de valoraciones de un banco.
 * Lo publica RatingUpdater dentro de su propia transacción, así que solo llega
 * a los clientes SSE si ese recálculo hizo commit.
 */
public record BenchRatingUpdatedEvent(Long benchID, @Nullable Double averageMark, int reviewCount) {}
