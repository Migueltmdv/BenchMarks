package gal.usc.etse.es.utils.patch;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * Las seis operaciones de JSON Patch (RFC 6902). En el JSON llegan en minúsculas ({@code "add"},
 * {@code "replace"}...), de ahí el {@code @JsonCreator}; un valor desconocido produce un 400.
 */
public enum JsonPatchOperationType {

    ADD, REMOVE, REPLACE, COPY, MOVE, TEST;

    @JsonCreator
    public static JsonPatchOperationType forValue(String value) {
        return JsonPatchOperationType.valueOf(value.toUpperCase());
    }
}
