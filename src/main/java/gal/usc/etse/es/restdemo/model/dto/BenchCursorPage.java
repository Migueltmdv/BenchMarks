package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Resultado de la paginación por cursor (BenchService.getBenchesAfter). El controlador lo convierte
 * en una colección HAL: los bancos van en _embedded.benches y el cursor siguiente en el enlace "next".
 */
@Schema(description = "Bloque de bancos paxinado por cursor (benchID do último elemento)")
public record BenchCursorPage(
        @Schema(description = "Bancos do bloque, por benchID ascendente") List<Bench> data,
        @Schema(description = "Cursor para pedir o seguinte bloque (null se non hai máis)", example = "42", nullable = true)
        @Nullable Long nextCursor) { }
