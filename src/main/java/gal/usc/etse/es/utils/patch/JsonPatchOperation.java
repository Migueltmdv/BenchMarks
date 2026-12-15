package gal.usc.etse.es.utils.patch;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;

import java.util.Objects;

/**
 * Una operación de un JSON Patch tal como llega en el cuerpo de la petición. El RFC llama {@code op}
 * al tipo de operación; {@code @JsonAlias} lo lee en el componente {@code operation}. {@code from}
 * solo lo usan copy y move, y {@code value} add, replace y test.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record JsonPatchOperation(@JsonAlias("op") JsonPatchOperationType operation, JsonPointer path, JsonPointer from, JsonNode value) { }
