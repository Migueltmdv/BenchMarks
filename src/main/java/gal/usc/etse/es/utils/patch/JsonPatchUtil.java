package gal.usc.etse.es.utils.patch;

import gal.usc.etse.es.utils.patch.exceptions.JsonPatchFailedException;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Set;

/**
 * Operaciones de bajo nivel sobre {@link JsonNode} que usa {@link JsonPatch}: leer, insertar y borrar
 * en una ruta JSON Pointer, y comprobar la lista de rutas modificables. Los errores se lanzan como
 * {@link JsonPatchFailedException} con un mensaje en gallego que llega al cliente.
 */
public class JsonPatchUtil {

    /**
     * Comprueba que cada operación solo escribe en rutas permitidas. {@code test} solo lee, así que
     * puede consultar cualquier ruta; {@code move} también borra su origen, que por eso debe ser editable.
     */
    public static void requireWritablePaths(List<JsonPatchOperation> operations, Set<String> writablePaths) {
        for (JsonPatchOperation operation : operations) {
            if (operation == null || operation.operation() == null || operation.path() == null) {
                throw new JsonPatchFailedException("Cada operación precisa op e path");
            }
            if (operation.operation() == JsonPatchOperationType.TEST) continue;
            requireWritable(operation.path(), writablePaths);
            if (operation.operation() == JsonPatchOperationType.MOVE && operation.from() != null) {
                requireWritable(operation.from(), writablePaths);
            }
        }
    }

    private static void requireWritable(JsonPointer path, Set<String> writablePaths) {
        if (!writablePaths.contains(path.toString())) {
            throw new JsonPatchFailedException("A ruta " + path + " non se pode modificar");
        }
    }

    /** Borra el nodo de la ruta, que tiene que existir. Borrar la raíz deja el documento a {@code null}. */
    public static JsonNode remove(JsonPointer pointer, JsonNode node) {
        at(node, pointer);
        if (pointer.matches()) {
            return NullNode.getInstance();
        }
        JsonNode parent = node.at(pointer.head());
        JsonPointer element = pointer.last();
        if (parent instanceof ArrayNode array) {
            array.remove(element.getMatchingIndex());
        } else if (parent instanceof ObjectNode object) {
            object.remove(element.getMatchingProperty());
        }
        return node;
    }

    /**
     * Escribe {@code value} en la ruta: en un objeto crea o sustituye la propiedad y en un array inserta
     * en la posición indicada ({@code -} añade al final). El padre de la ruta tiene que existir.
     */
    public static JsonNode put(JsonNode value, JsonPointer pointer, JsonNode node) {
        if (value == null) {
            throw new JsonPatchFailedException("Falta value en " + pointer);
        }
        if (pointer.matches()) {
            return value;
        }
        JsonNode parent = node.at(pointer.head());
        JsonPointer element = pointer.last();
        if (parent instanceof ObjectNode object) {
            object.set(element.getMatchingProperty(), value);
            return node;
        }
        if (parent instanceof ArrayNode array) {
            int index = "-".equals(element.getMatchingProperty()) ? array.size() : element.getMatchingIndex();
            if (index >= 0 && index <= array.size()) {
                array.insert(index, value);
                return node;
            }
        }
        throw new JsonPatchFailedException("Ruta de destino non válida: " + pointer);
    }

    /** Devuelve el nodo de la ruta o falla si no existe. */
    public static JsonNode at(JsonNode node, JsonPointer pointer) {
        if (pointer == null) {
            throw new JsonPatchFailedException("Falta a ruta de orixe");
        }
        JsonNode value = node.at(pointer);
        if (value.isMissingNode()) {
            throw new JsonPatchFailedException("A ruta non existe: " + pointer);
        }
        return value;
    }
}
