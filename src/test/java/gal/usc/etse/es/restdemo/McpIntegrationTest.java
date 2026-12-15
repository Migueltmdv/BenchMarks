package gal.usc.etse.es.restdemo;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Comprueba la capa MCP ({@code /mcp}): el flujo JSON-RPC 2.0 escrito a mano
 * ({@code initialize}, {@code tools/list}, {@code tools/call}), la interoperabilidad con el
 * cliente oficial del MCP Java SDK y que la seguridad es la misma que en REST: sin token da 401
 * y el autor de una valoración creada por MCP es el usuario del JWT.
 *
 * <p>Levanta un servidor HTTP real (puerto aleatorio) en lugar de MockMvc porque el cliente
 * del SDK necesita conectarse por red.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.docker.compose.enabled=false")
@Import(TestcontainersConfiguration.class)
class McpIntegrationTest {
    private static final String ACCEPT_MCP = "application/json, text/event-stream";

    @LocalServerPort
    int port;

    @Autowired
    JsonMapper mapper;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private int nextId = 1;

    @Test
    void rejectsMcpRequestsWithoutValidToken() throws Exception {
        String initialize = rpc("initialize", initializeParams());

        HttpResponse<String> anonymous = post("/mcp", null, initialize);
        assertThat(anonymous.statusCode()).isEqualTo(401);
        assertThat(anonymous.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");

        HttpResponse<String> forged = post("/mcp", "Bearer non.e.valido", initialize);
        assertThat(forged.statusCode()).isEqualTo(401);
    }

    @Test
    void speaksJsonRpcAndCreatesReviewsAsTheAuthenticatedUser() throws Exception {
        String user = register();
        String bearer = login(user);

        JsonNode init = call(bearer, "initialize", initializeParams());
        assertThat(init.at("/result/serverInfo/name").asString()).isEqualTo("benchmarks");
        assertThat(init.at("/result/capabilities").has("tools")).isTrue();
        assertThat(init.at("/result/capabilities").has("resources")).isTrue();
        assertThat(init.at("/result/capabilities").has("prompts")).isTrue();
        assertThat(post("/mcp", bearer, notification("notifications/initialized")).statusCode()).isEqualTo(202);

        JsonNode tools = call(bearer, "tools/list", Map.of()).at("/result/tools");
        List<String> names = new ArrayList<>();
        tools.forEach(tool -> names.add(tool.get("name").asString()));
        assertThat(names).contains("buscar_bancos", "detalle_banco", "valoracions_dun_banco", "mellores_bancos",
                "valorar_banco");
        JsonNode valorar = find(tools, "valorar_banco");
        assertThat(valorar.get("description").asString()).contains("confirmación explícita");
        assertThat(valorar.at("/inputSchema/required").toString()).contains("bancoId", "nota");
        assertThat(valorar.at("/annotations/readOnlyHint").asBoolean()).isFalse();
        assertThat(find(tools, "buscar_bancos").at("/annotations/readOnlyHint").asBoolean()).isTrue();

        JsonNode search = toolResult(callTool(bearer, "buscar_bancos", Map.of("texto", "wood", "tamano", 5)));
        assertThat(search.get("total").asLong()).isPositive();
        search.get("resultados").forEach(bench -> assertThat(bench.get("tipo").asString()).containsIgnoringCase("wood"));
        long benchId = search.at("/resultados/0/id").asLong();

        // Un tamaño fuera de rango o un parámetro desconocido devuelven isError sin ejecutar la herramienta.
        assertThat(callTool(bearer, "buscar_bancos", Map.of("tamano", 500)).at("/result/isError").asBoolean()).isTrue();
        assertThat(callTool(bearer, "buscar_bancos", Map.of("query", "x")).at("/result/isError").asBoolean()).isTrue();

        String note = "Valoración MCP " + UUID.randomUUID();
        JsonNode created = toolResult(callTool(bearer, "valorar_banco",
                Map.of("bancoId", benchId, "nota", 9, "comentario", note)));
        assertThat(created.get("creada").asBoolean()).isTrue();
        assertThat(created.at("/valoracion/autor").asString()).isEqualTo(user);
        assertThat(created.at("/valoracion/nota").asInt()).isEqualTo(9);

        // La nota se valida de forma estricta: ni fuera de 0..10, ni con decimales, ni como texto.
        for (Object badMark : List.of(11, -1, 7.5, "8")) {
            JsonNode rejected = callTool(bearer, "valorar_banco", Map.of("bancoId", benchId, "nota", badMark));
            assertThat(rejected.at("/result/isError").asBoolean()).as("nota %s", badMark).isTrue();
        }
        assertThat(callTool(bearer, "valorar_banco", Map.of("bancoId", 999_999, "nota", 5))
                .at("/result/isError").asBoolean()).isTrue();

        // La valoración creada por MCP se ve en la API REST, una sola vez y con el usuario del JWT como autor.
        HttpResponse<String> rest = get("/valoraciones?userId=" + user, bearer);
        assertThat(rest.statusCode()).isEqualTo(200);
        JsonNode page = mapper.readTree(rest.body());
        assertThat(page.at("/page/totalElements").asLong()).isEqualTo(1);
        assertThat(page.at("/_embedded/reviews/0/note").asString()).isEqualTo(note);
        assertThat(page.at("/_embedded/reviews/0/mark").asInt()).isEqualTo(9);
        assertThat(page.at("/_embedded/reviews/0/reviewer/userID").asString()).isEqualTo(user);
        assertThat(page.at("/_embedded/reviews/0/benchOfReview/benchID").asLong()).isEqualTo(benchId);

        // Y también en las herramientas de consulta.
        JsonNode reviews = toolResult(callTool(bearer, "valoracions_dun_banco", Map.of("bancoId", benchId)));
        assertThat(reviews.get("resultados").toString()).contains(note);
        JsonNode detail = toolResult(callTool(bearer, "detalle_banco", Map.of("bancoId", benchId)));
        assertThat(detail.at("/banco/id").asLong()).isEqualTo(benchId);
        assertThat(detail.get("numValoracions").asLong()).isPositive();
        // Nunca se exponen datos personales de los usuarios.
        assertThat(reviews.toString() + detail).doesNotContain("birthday", "password");
    }

    @Test
    void worksWithTheOfficialMcpJavaClient() throws Exception {
        String user = register();
        String bearer = login(user);
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/mcp")
                .httpRequestCustomizer((request, method, endpoint, body, context) ->
                        request.header("Authorization", bearer))
                .build();
        try (McpSyncClient client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(20)).build()) {
            client.initialize();

            assertThat(client.listTools().tools()).extracting(McpSchema.Tool::name)
                    .contains("buscar_bancos", "mellores_bancos", "valorar_banco");

            McpSchema.CallToolResult best = client.callTool(
                    new McpSchema.CallToolRequest("mellores_bancos", Map.of("criterio", "gustos", "tamano", 3)));
            assertThat(best.isError()).isFalse();
            JsonNode ranking = mapper.readTree(((McpSchema.TextContent) best.content().getFirst()).text());
            assertThat(ranking).hasSize(3);
            assertThat(ranking.at("/0/banco/gustos").asInt()).isGreaterThanOrEqualTo(ranking.at("/1/banco/gustos").asInt());

            McpSchema.CallToolResult invalid = client.callTool(
                    new McpSchema.CallToolRequest("mellores_bancos", Map.of("criterio", "mellores")));
            assertThat(invalid.isError()).isTrue();

            McpSchema.ReadResourceResult rules = client.readResource(
                    McpSchema.ReadResourceRequest.builder("bancos://normas-valoracion").build());
            assertThat(((McpSchema.TextResourceContents) rules.contents().getFirst()).text()).contains("0 a 10");

            McpSchema.GetPromptResult prompt = client.getPrompt(McpSchema.GetPromptRequest.builder("recomendar_banco")
                    .arguments(Map.of("preferencias", "sombra e vistas", "tipo", "Stone")).build());
            assertThat(((McpSchema.TextContent) prompt.messages().getFirst().content()).text())
                    .contains("sombra e vistas", "valorar_banco");
        }
    }

    private static Map<String, Object> initializeParams() {
        return Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of(),
                "clientInfo", Map.of("name", "test", "version", "1.0"));
    }

    private String rpc(String method, Object params) {
        return mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", nextId++, "method", method, "params", params));
    }

    private String notification(String method) {
        return mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "method", method));
    }

    private JsonNode call(String bearer, String method, Object params) throws Exception {
        HttpResponse<String> response = post("/mcp", bearer, rpc(method, params));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.has("error")).as(response.body()).isFalse();
        return body;
    }

    private JsonNode callTool(String bearer, String name, Map<String, Object> arguments) throws Exception {
        return call(bearer, "tools/call", Map.of("name", name, "arguments", arguments));
    }

    /** Contenido JSON de una respuesta correcta de {@code tools/call}. */
    private JsonNode toolResult(JsonNode response) {
        assertThat(response.at("/result/isError").asBoolean()).as(response.toString()).isFalse();
        return mapper.readTree(response.at("/result/content/0/text").asString());
    }

    private static JsonNode find(JsonNode tools, String name) {
        for (JsonNode tool : tools) {
            if (name.equals(tool.get("name").asString())) return tool;
        }
        throw new AssertionError("Non está a tool " + name);
    }

    private HttpResponse<String> post(String path, String bearer, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header("Accept", ACCEPT_MCP)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (bearer != null) request.header("Authorization", bearer);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).header("Authorization", bearer)
                .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String register() throws Exception {
        String id = "mcp." + UUID.randomUUID().toString().substring(0, 8);
        HttpResponse<String> response = post("/auth/register", null,
                "{\"userID\":\"" + id + "\",\"password\":\"Contrasinal1\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return id;
    }

    private String login(String user) throws Exception {
        HttpResponse<String> response = post("/auth/login", null,
                "{\"userID\":\"" + user + "\",\"password\":\"Contrasinal1\"}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
        return response.headers().firstValue("Authorization").orElseThrow();
    }
}
