package gal.usc.etse.es.utils.patch;

import gal.usc.etse.es.utils.patch.exceptions.JsonPatchFailedException;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

public class JsonPatchUtil {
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
