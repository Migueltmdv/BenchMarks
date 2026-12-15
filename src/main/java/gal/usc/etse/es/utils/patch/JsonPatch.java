package gal.usc.etse.es.utils.patch;

import gal.usc.etse.es.utils.patch.exceptions.JsonPatchFailedException;

import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Set;

/**
 * JSON Patch (RFC 6902) sobre {@link JsonNode}. Los servicios convierten el recurso en JSON, le aplican
 * el parche y validan el resultado antes de guardarlo, así que un parche nunca escribe directamente en
 * la entidad. Las operaciones se aplican en orden y cualquier fallo interrumpe todo el parche.
 */
public class JsonPatch {

    /**
     * Aplica el parche solo si todas las rutas que modifica están en {@code writablePaths}
     * (por ejemplo {@code /type} o {@code /photo/photoID}). Las rutas que calcula el servidor
     * (identificadores, contadores, propietario) quedan fuera de la lista y responden 422.
     * La comprobación se hace antes de aplicar nada, para no dejar el documento a medias.
     */
    public static JsonNode apply(List<JsonPatchOperation> patchOperations, JsonNode rootDocument, Set<String> writablePaths)
            throws JsonPatchFailedException {
        JsonPatchUtil.requireWritablePaths(patchOperations, writablePaths);
        return apply(patchOperations, rootDocument);
    }

    /** Aplica las operaciones sin restringir las rutas. */
    public static JsonNode apply(List<JsonPatchOperation> patchOperations, JsonNode rootDocument) throws JsonPatchFailedException {
        for (JsonPatchOperation instruction : patchOperations) {
            if (instruction == null || instruction.operation() == null || instruction.path() == null) {
                throw new JsonPatchFailedException("Cada operación precisa op e path");
            }
            rootDocument = switch (instruction.operation()) {
                case ADD -> add(instruction.path(), instruction.value(), rootDocument);
                case REMOVE -> remove(instruction.path(), rootDocument);
                case REPLACE -> replace(instruction.path(), instruction.value(), rootDocument);
                case COPY -> copy(instruction.path(), instruction.from(), rootDocument);
                case MOVE -> move(instruction.path(), instruction.from(), rootDocument);
                case TEST -> test(instruction.path(), instruction.value(), rootDocument);
            };
        }
        return rootDocument;
    }

    /** Los números se comparan por valor, de modo que {@code 7} y {@code 7.0} se consideran iguales. */
    private static JsonNode test(JsonPointer path, JsonNode expected, JsonNode document) {
        JsonNode actual = document.at(path);
        if (expected == null || actual.isMissingNode() || !actual.equals((left, right) -> {
            if (left.isNumber() && right.isNumber()) {
                return left.decimalValue().compareTo(right.decimalValue());
            }
            return left.equals(right) ? 0 : 1;
        }, expected)) {
            throw new JsonPatchFailedException("Fallou a operación test en " + path);
        }
        return document;
    }

    public static JsonNode add(JsonPointer path, JsonNode value, JsonNode document) throws JsonPatchFailedException {
        return JsonPatchUtil.put(value, path, document);
    }

    public static JsonNode copy(JsonPointer path, JsonPointer from, JsonNode document) throws JsonPatchFailedException {
        return JsonPatchUtil.put(JsonPatchUtil.at(document, from).deepCopy(), path, document);
    }

    /** Un nodo no se puede mover dentro de sí mismo (RFC 6902, sección 4.4). */
    public static JsonNode move(JsonPointer path, JsonPointer from, JsonNode document) throws JsonPatchFailedException {
        JsonNode value = JsonPatchUtil.at(document, from);
        if (from.equals(path)) {
            return document;
        }
        if (path.toString().startsWith(from.toString() + "/")) {
            throw new JsonPatchFailedException("A ruta de destino está dentro da ruta de orixe");
        }
        return JsonPatchUtil.put(value, path, JsonPatchUtil.remove(from, document));
    }

    public static JsonNode remove(JsonPointer path, JsonNode document) throws JsonPatchFailedException {
        return JsonPatchUtil.remove(path, document);
    }

    /** A diferencia de {@code add}, la ruta tiene que existir. */
    public static JsonNode replace(JsonPointer path, JsonNode value, JsonNode document) throws JsonPatchFailedException {
        JsonPatchUtil.at(document, path);
        return JsonPatchUtil.put(value, path, JsonPatchUtil.remove(path, document));
    }
}
