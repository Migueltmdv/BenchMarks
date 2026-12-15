package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.PreconditionFailedException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;

/**
 * Validadores ETag y peticiones condicionales (RFC 9110, sección 13).
 * <p>
 * El ETag es un hash MD5 de la representación que se devuelve (el DTO serializado), así que
 * cambia siempre que cambia algún dato visible. Es un ETag fuerte ("...", no W/"..."): dos
 * representaciones con el mismo ETag son idénticas byte a byte, que es lo que exige If-Match.
 * Un ETag débil solo valdría para If-None-Match.
 * <ul>
 *   <li>If-None-Match en GET (validar la caché): lo resuelve Spring al devolver una
 *       ResponseEntity con eTag, respondiendo 304 sin cuerpo si coincide.</li>
 *   <li>If-Match en PATCH/DELETE (concurrencia optimista): si el cliente lo envía y no
 *       coincide con el estado actual, 412. Es opcional para no romper clientes existentes.</li>
 * </ul>
 */
@Component
public class ETags {
    private final JsonMapper mapper;

    public ETags(JsonMapper mapper) {
        this.mapper = mapper;
    }

    /** ETag fuerte del estado del recurso: "md5 del JSON". */
    public String of(Object state) {
        return "\"" + DigestUtils.md5DigestAsHex(mapper.writeValueAsBytes(state)) + "\"";
    }

    /**
     * Respuesta 200 de un detalle con su ETag. Cache-Control: no-cache obliga a revalidar
     * siempre (If-None-Match -> 304), y private + Vary: Authorization impiden que una caché
     * compartida sirva a un usuario la representación pedida por otro (p. ej. un perfil con
     * la fecha de nacimiento, que solo ve su dueño).
     */
    public ResponseEntity.BodyBuilder ok(Object state) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .varyBy(HttpHeaders.AUTHORIZATION)
                .eTag(of(state));
    }

    /**
     * Comprueba la cabecera If-Match contra los ETag actuales del recurso (uno por
     * representación: p. ej. la v1 y la v2 de un banco). Sin cabecera no hace nada;
     * "*" vale para cualquier recurso existente. Los ETag débiles (W/) nunca coinciden,
     * porque If-Match usa la comparación fuerte.
     */
    public void checkIfMatch(@Nullable String ifMatch, String... current) {
        if (ifMatch == null || ifMatch.isBlank()) return;
        boolean matches = Arrays.stream(ifMatch.split(","))
                .map(String::strip)
                .anyMatch(tag -> tag.equals("*") || Arrays.asList(current).contains(tag));
        if (!matches) {
            throw new PreconditionFailedException(current[0]);
        }
    }
}
