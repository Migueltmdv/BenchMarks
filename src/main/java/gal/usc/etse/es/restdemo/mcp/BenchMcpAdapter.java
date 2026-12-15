package gal.usc.etse.es.restdemo.mcp;

import gal.usc.etse.es.restdemo.exception.BenchNotFoundException;
import gal.usc.etse.es.restdemo.exception.DuplicateReviewException;
import gal.usc.etse.es.restdemo.exception.PhotoNotFoundException;
import gal.usc.etse.es.restdemo.model.GeoPoint;
import gal.usc.etse.es.restdemo.model.dto.Bench;
import gal.usc.etse.es.restdemo.model.dto.BenchFilter;
import gal.usc.etse.es.restdemo.model.dto.Valoracion;
import gal.usc.etse.es.restdemo.service.BenchService;
import gal.usc.etse.es.restdemo.service.ValoracionService;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.PromptMessage;
import io.modelcontextprotocol.spec.McpSchema.Role;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.ai.mcp.annotation.McpArg;
import org.springframework.ai.mcp.annotation.McpPrompt;
import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Capa de acceso MCP (Model Context Protocol) para clientes de IA: tools, un resource y un prompt.
 * <p>
 * Es un adaptador de entrada más, como los controladores REST: no tiene reglas de negocio, solo traduce
 * las llamadas JSON-RPC a los mismos servicios ({@link BenchService}, {@link ValoracionService}). Por eso
 * una valoración creada por MCP cumple las mismas reglas que una creada por REST.
 * <ul>
 *   <li>Seguridad: /mcp pasa por la misma SecurityFilterChain que REST (JWT en 'Authorization: Bearer').
 *       El transporte stateless ejecuta cada tool en el hilo de la petición HTTP, así que el SecurityContext
 *       está disponible y el {@code @PreAuthorize} de la clase se aplica igual que en los controladores.</li>
 *   <li>Las descripciones (en gallego) son parte del contrato: el modelo decide con ellas qué tool usar y
 *       con qué argumentos. Los nombres de los campos de las respuestas también están en gallego.</li>
 *   <li>Quien llama es un modelo, no un formulario: los argumentos se validan de forma estricta y los errores
 *       vuelven como resultado {@code isError} con una explicación, para que pueda corregirse solo.</li>
 *   <li>Solo se devuelven datos públicos, nunca datos personales como la fecha de nacimiento.</li>
 * </ul>
 */
@Component
@PreAuthorize("hasAnyRole('USER','ADMIN')")
public class BenchMcpAdapter {
    static final int MAX_PAGE_SIZE = 20;
    static final int DEFAULT_PAGE_SIZE = 10;
    static final int MAX_PAGE = 1000;
    static final int MAX_NOTE_LENGTH = 2000;

    private final BenchService benches;
    private final ValoracionService reviews;
    private final Validator validator;
    private final ObjectWriter json;

    public BenchMcpAdapter(BenchService benches, ValoracionService reviews, Validator validator, JsonMapper mapper) {
        this.benches = benches;
        this.reviews = reviews;
        this.validator = validator;
        // JSON compacto, sin sangría, para gastar menos tokens del contexto del modelo.
        this.json = mapper.writer().without(SerializationFeature.INDENT_OUTPUT);
    }

    /** Banco en las respuestas de las tools; "mapa" es un enlace a OpenStreetMap que el modelo puede mostrar. */
    public record BancoMcp(Long id, String tipo, String coordenadas, Integer gustos, Long fotoId, String mapa) {
        static BancoMcp from(Bench bench) {
            GeoPoint point = GeoPoint.parse(bench.cords());
            String map = point == null ? null : "https://www.openstreetmap.org/?mlat=%s&mlon=%s#map=18/%s/%s"
                    .formatted(point.latitude(), point.longitude(), point.latitude(), point.longitude());
            return new BancoMcp(bench.benchID(), bench.type(), bench.cords(), bench.likes(),
                    bench.photo() == null ? null : bench.photo().photoID(), map);
        }
    }

    public record ValoracionMcp(Long id, Long bancoId, String autor, Integer nota, String comentario, LocalDate data) {
        static ValoracionMcp from(Valoracion review) {
            return new ValoracionMcp(review.reviewId(),
                    review.benchOfReview() == null ? null : review.benchOfReview().benchID(),
                    // Solo el identificador público del autor: ni nombre real ni fecha de nacimiento.
                    review.reviewer() == null ? null : review.reviewer().userID(),
                    review.mark(), review.note(), review.date());
        }
    }

    public record BancoValorado(BancoMcp banco, long numValoracions) { }

    public record DetalleBanco(BancoMcp banco, String propietario, long numValoracions,
                               List<ValoracionMcp> ultimasValoracions) { }

    public record Paxina<T>(List<T> resultados, int paxina, int tamano, long total, boolean haiMais) {
        static <S, T> Paxina<T> of(Page<S> page, List<T> content) {
            return new Paxina<>(content, page.getNumber(), page.getSize(), page.getTotalElements(), page.hasNext());
        }
    }

    @McpTool(name = "buscar_bancos",
            title = "Buscar bancos",
            description = """
                    Busca bancos públicos do catálogo de BenchMarks. Úsaa cando o usuario queira atopar \
                    bancos por tipo (material ou estilo, en inglés: Wooden, Stone, Metal, Concrete...) ou por un \
                    texto que apareza no tipo ou nas coordenadas. Se 'texto' ten valor, ignórase 'tipo'. \
                    Sen filtros devolve todo o catálogo paxinado. Resposta JSON: {resultados:[{id, tipo, \
                    coordenadas ("lat,lon"), gustos, fotoId, mapa}], paxina, tamano, total, haiMais}. \
                    Usa o 'id' doutros resultados para detalle_banco, valoracions_dun_banco ou valorar_banco.""",
            annotations = @McpTool.McpAnnotations(title = "Buscar bancos", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult buscarBancos(
            @McpToolParam(required = false, description = "Texto libre (1-100 caracteres) que se busca no tipo ou nas coordenadas, sen distinguir maiúsculas. Exemplo: \"wood\" ou \"42.88\".")
            String texto,
            @McpToolParam(required = false, description = "Filtro por tipo de banco (1-50 caracteres), coincidencia parcial sen distinguir maiúsculas. Exemplo: \"Stone\".")
            String tipo,
            @McpToolParam(required = false, description = "Número de páxina empezando en 0 (enteiro 0-1000). Por defecto 0.")
            Integer paxina,
            @McpToolParam(required = false, description = "Resultados por páxina (enteiro 1-20). Por defecto 10.")
            Integer tamano,
            CallToolRequest request) {
        try {
            Args args = new Args(request, "texto", "tipo", "paxina", "tamano");
            String q = args.text("texto", 100, false);
            String type = args.text("tipo", 50, false);
            int page = args.integer("paxina", 0, MAX_PAGE, 0);
            int size = args.integer("tamano", 1, MAX_PAGE_SIZE, DEFAULT_PAGE_SIZE);

            Page<Bench> result = benches.getBenches(new BenchFilter(type, q, null, 0, null), PageRequest.of(page, size, Sort.by("benchID")));
            return ok(Paxina.of(result, result.getContent().stream().map(BancoMcp::from).toList()));
        } catch (InvalidArgument e) {
            return error(e.getMessage());
        }
    }

    @McpTool(name = "detalle_banco",
            title = "Detalle dun banco",
            description = """
                    Devolve a ficha dun banco concreto a partir do seu id: tipo, coordenadas, número de gustos, \
                    propietario (usuario que o deu de alta), número total de valoracións e as 3 valoracións máis \
                    recentes. Úsaa cando xa coñezas o id (por exemplo, tras buscar_bancos). Se o id non existe \
                    devolve un erro.""",
            annotations = @McpTool.McpAnnotations(title = "Detalle dun banco", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult detalleBanco(
            @McpToolParam(description = "Identificador numérico do banco (enteiro positivo), o campo 'id' de buscar_bancos.")
            Long bancoId,
            CallToolRequest request) {
        try {
            Args args = new Args(request, "bancoId");
            long id = args.id("bancoId");
            Bench bench = benches.getBench(id);
            Page<Valoracion> latest = reviews.getValoraciones(id, null, PageRequest.of(0, 3, newestFirst()));
            return ok(new DetalleBanco(BancoMcp.from(bench), bench.owner(), latest.getTotalElements(),
                    latest.getContent().stream().map(ValoracionMcp::from).toList()));
        } catch (InvalidArgument e) {
            return error(e.getMessage());
        } catch (BenchNotFoundException e) {
            return notFound(e);
        }
    }

    @McpTool(name = "valoracions_dun_banco",
            title = "Valoracións dun banco",
            description = """
                    Lista as valoracións (reseñas) dun banco, das máis recentes ás máis antigas, paxinadas. \
                    Cada valoración ten: id, bancoId, autor (identificador público do usuario), nota (enteiro \
                    0-10), comentario e data (AAAA-MM-DD). Úsaa para resumir a opinión da xente sobre un banco.""",
            annotations = @McpTool.McpAnnotations(title = "Valoracións dun banco", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult valoracionsDunBanco(
            @McpToolParam(description = "Identificador numérico do banco (enteiro positivo).")
            Long bancoId,
            @McpToolParam(required = false, description = "Número de páxina empezando en 0 (enteiro 0-1000). Por defecto 0.")
            Integer paxina,
            @McpToolParam(required = false, description = "Valoracións por páxina (enteiro 1-20). Por defecto 10.")
            Integer tamano,
            CallToolRequest request) {
        try {
            Args args = new Args(request, "bancoId", "paxina", "tamano");
            long id = args.id("bancoId");
            int page = args.integer("paxina", 0, MAX_PAGE, 0);
            int size = args.integer("tamano", 1, MAX_PAGE_SIZE, DEFAULT_PAGE_SIZE);
            benches.getBench(id); // Un banco inexistente es un error explícito, no una lista vacía.
            Page<Valoracion> result = reviews.getValoraciones(id, null, PageRequest.of(page, size, newestFirst()));
            return ok(Paxina.of(result, result.getContent().stream().map(ValoracionMcp::from).toList()));
        } catch (InvalidArgument e) {
            return error(e.getMessage());
        } catch (BenchNotFoundException e) {
            return notFound(e);
        }
    }

    @McpTool(name = "mellores_bancos",
            title = "Mellores bancos",
            description = """
                    Ranking dos bancos máis populares. criterio="valoracions" ordena polos que teñen máis \
                    valoracións; criterio="gustos" ordena polos que teñen máis 'me gusta'. Opcionalmente filtra \
                    por tipo. Resposta JSON: lista de {banco:{id, tipo, coordenadas, gustos, fotoId, mapa}, \
                    numValoracions}. Úsaa para recomendar bancos cando o usuario non indica un concreto.""",
            annotations = @McpTool.McpAnnotations(title = "Mellores bancos", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult melloresBancos(
            @McpToolParam(description = "Criterio de ordenación: exactamente \"valoracions\" ou \"gustos\".")
            String criterio,
            @McpToolParam(required = false, description = "Filtro opcional por tipo de banco (1-50 caracteres), p. ex. \"Wooden\".")
            String tipo,
            @McpToolParam(required = false, description = "Cantos bancos devolver (enteiro 1-20). Por defecto 5.")
            Integer tamano,
            CallToolRequest request) {
        try {
            Args args = new Args(request, "criterio", "tipo", "tamano");
            String criterion = args.text("criterio", 20, true);
            String type = args.text("tipo", 50, false);
            int size = args.integer("tamano", 1, MAX_PAGE_SIZE, 5);
            Sort sort = switch (criterion) {
                // El mismo orden que GET /benches?sort=-reviews en REST.
                case "valoracions" -> Sort.by(Sort.Order.desc("reviews"));
                case "gustos" -> Sort.by(Sort.Order.desc("likes"), Sort.Order.asc("benchID"));
                default -> throw new InvalidArgument(
                        "'criterio' debe ser exactamente \"valoracions\" ou \"gustos\" (recibido: \"" + criterion + "\").");
            };
            Page<Bench> result = benches.getBenches(new BenchFilter(type, null, null, 0, null), PageRequest.of(0, size, sort));
            return ok(result.getContent().stream()
                    .map(bench -> new BancoValorado(BancoMcp.from(bench), countReviews(bench.benchID())))
                    .toList());
        } catch (InvalidArgument e) {
            return error(e.getMessage());
        }
    }

    @McpTool(name = "valorar_banco",
            title = "Valorar un banco",
            description = """
                    CREA unha valoración nova dun banco en nome do usuario autenticado (o dono do token). \
                    Ten efectos permanentes e é pública: ANTES de chamala móstralle ao usuario o banco (id e \
                    tipo), a nota e o comentario exactos e pídelle confirmación explícita; non a invoques por \
                    iniciativa propia nin inventes a nota. Cada chamada crea unha valoración distinta, así que \
                    non a repitas se xa respondeu con éxito. A nota é un ENTEIRO de 0 (pésimo) a 10 (perfecto), \
                    sen decimais; consulta o recurso bancos://normas-valoracion para a escala. Devolve a \
                    valoración creada.""",
            annotations = @McpTool.McpAnnotations(title = "Valorar un banco", readOnlyHint = false,
                    destructiveHint = false, idempotentHint = false, openWorldHint = false))
    public CallToolResult valorarBanco(
            @McpToolParam(description = "Identificador numérico do banco que se valora (enteiro positivo).")
            Long bancoId,
            @McpToolParam(description = "Nota: número enteiro entre 0 e 10, ambos incluídos (sen decimais).")
            Integer nota,
            @McpToolParam(required = false, description = "Comentario opcional en texto libre (ata 2000 caracteres), escrito ou aprobado polo usuario.")
            String comentario,
            CallToolRequest request) {
        try {
            Args args = new Args(request, "bancoId", "nota", "comentario");
            long id = args.id("bancoId");
            int mark = args.integer("nota", 0, 10, null);
            String note = args.text("comentario", MAX_NOTE_LENGTH, false);

            // El mismo DTO y las mismas reglas de Bean Validation que POST /valoraciones.
            Valoracion dto = new Valoracion(null, null, Bench.reference(id),
                    null, null, mark, note);
            Set<ConstraintViolation<Valoracion>> violations = validator.validate(dto);
            if (!violations.isEmpty()) {
                return error(violations.stream().map(ConstraintViolation::getMessage).sorted()
                        .reduce((a, b) -> a + "; " + b).orElse("Datos non válidos"));
            }

            // El autor sale del SecurityContext (el JWT de la petición HTTP), nunca de un argumento.
            Valoracion created = reviews.addValoracion(dto, currentUser().getName());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("creada", true);
            body.put("valoracion", ValoracionMcp.from(created));
            return ok(body);
        } catch (InvalidArgument e) {
            return error(e.getMessage());
        } catch (BenchNotFoundException e) {
            return notFound(e);
        } catch (DuplicateReviewException e) {
            return error("Xa valoraches este banco (valoración " + e.getExistingId()
                    + "). Cada usuario só pode valorar un banco unha vez; non repitas a chamada.");
        } catch (PhotoNotFoundException | ResponseStatusException e) {
            return error("Non se puido crear a valoración: " + e.getMessage());
        }
    }

    @McpResource(uri = "bancos://normas-valoracion",
            name = "normas-valoracion",
            title = "Normas e escala de valoración de bancos",
            description = "Escala de notas (enteiros 0-10), significado de cada tramo e normas para escribir unha valoración en BenchMarks. Léeo antes de usar valorar_banco.",
            mimeType = "text/markdown")
    public String normasValoracion() {
        return """
                # Normas de valoración de BenchMarks

                ## Escala (nota enteira de 0 a 10, sen decimais)
                - 0-2: inutilizable (roto, sucio ou perigoso).
                - 3-4: malo (incómodo, mal situado ou moi deteriorado).
                - 5-6: correcto (cumpre, sen máis).
                - 7-8: bo (cómodo, limpo e cun bo contorno).
                - 9-10: excelente (vistas, sombra, comodidade; paga a pena ir a velo).

                ## Normas
                1. Valora só bancos que existan no catálogo (usa o seu id).
                2. O autor é sempre o usuario autenticado; non se pode valorar en nome doutra persoa.
                3. Comentario opcional, ata 2000 caracteres, sobre o banco (comodidade, estado, contorno, vistas).
                   Sen datos persoais nin insultos.
                4. Cada valoración é pública. Un axente debe pedir confirmación explícita ao usuario antes de crear unha.
                5. Para corrixir ou borrar unha valoración usa a API REST (PATCH/DELETE /valoraciones/{id});
                   só o autor ou un administrador poden facelo.
                """;
    }

    @McpPrompt(name = "recomendar_banco",
            title = "Recomendar un banco",
            description = "Fluxo guiado para recomendarlle ao usuario un banco segundo as súas preferencias, apoiándose nas ferramentas de consulta e, se o usuario quere, valoralo despois.")
    public GetPromptResult recomendarBanco(
            @McpArg(name = "preferencias", description = "Que busca o usuario: comodidade, vistas, sombra, zona, etc.", required = true)
            String preferencias,
            @McpArg(name = "tipo", description = "Tipo de banco preferido (opcional), p. ex. Wooden ou Stone.", required = false)
            String tipo) {
        String type = tipo == null || tipo.isBlank() ? "calquera tipo" : "tipo \"" + tipo.strip() + "\"";
        String instructions = """
                Actúa como guía de bancos públicos de BenchMarks.
                O usuario busca: %s. Prefire %s.
                1. Usa 'mellores_bancos' (criterio "valoracions" e despois "gustos") e, se procede, 'buscar_bancos' co tipo.
                2. Para os 2-3 candidatos mellores, consulta 'detalle_banco' e 'valoracions_dun_banco' e resume o que opina a xente.
                3. Recomenda un banco explicando o porqué e inclúe a ligazón 'mapa'.
                4. Se o usuario quere valoralo, le o recurso 'bancos://normas-valoracion', propón nota e comentario
                   e PIDE CONFIRMACIÓN EXPLÍCITA antes de chamar a 'valorar_banco'.
                Non inventes bancos nin datos: usa só o que devolven as ferramentas.
                """.formatted(preferencias == null || preferencias.isBlank() ? "un bo banco" : preferencias.strip(), type);
        return new GetPromptResult("Recomendación de bancos",
                List.of(new PromptMessage(Role.USER, TextContent.builder(instructions).build())), null);
    }

    /** Recuento exacto con COUNT, como el orden por "reviews"; reviewCount del banco se actualiza en diferido. */
    private long countReviews(Long benchId) {
        return reviews.getValoraciones(benchId, null, PageRequest.of(0, 1)).getTotalElements();
    }

    private static Sort newestFirst() {
        return Sort.by(Sort.Order.desc("date"), Sort.Order.desc("reviewId"));
    }

    private static Authentication currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            // No debería ocurrir: la SecurityFilterChain y el @PreAuthorize ya lo impiden.
            throw new IllegalStateException("Precisas iniciar sesión");
        }
        return authentication;
    }

    private CallToolResult ok(Object value) {
        return CallToolResult.builder().addTextContent(json.writeValueAsString(value)).isError(false).build();
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().addTextContent(message).isError(true).build();
    }

    private static CallToolResult notFound(BenchNotFoundException e) {
        return error("Non existe ningún banco co id " + e.getId() + ". Usa buscar_bancos para atopar ids válidos.");
    }

    /** Argumento no válido: llega al cliente como resultado isError, con el motivo, para que se corrija. */
    static final class InvalidArgument extends RuntimeException {
        InvalidArgument(String message) { super(message); }
    }

    /**
     * Validación estricta de los argumentos tal como llegan en la llamada, antes de que Spring AI los convierta:
     * rechaza parámetros desconocidos, números con decimales o fuera de rango y textos vacíos o demasiado largos.
     * Sin esto, un 7.5 se truncaría a 7 en silencio y un parámetro mal escrito se ignoraría.
     */
    static final class Args {
        private final Map<String, Object> raw;

        Args(CallToolRequest request, String... accepted) {
            this.raw = request == null || request.arguments() == null ? Map.of() : request.arguments();
            Set<String> unknown = new TreeSet<>(raw.keySet());
            unknown.removeAll(List.of(accepted));
            if (!unknown.isEmpty()) {
                throw new InvalidArgument("Parámetros descoñecidos: " + unknown + ". Os aceptados son: "
                        + String.join(", ", accepted) + ".");
            }
        }

        String text(String name, int maxLength, boolean required) {
            Object value = raw.get(name);
            if (value == null) {
                if (required) throw new InvalidArgument("Falta o parámetro obrigatorio '" + name + "'.");
                return null;
            }
            if (!(value instanceof String text)) {
                throw new InvalidArgument("'" + name + "' debe ser un texto.");
            }
            String stripped = text.strip();
            if (stripped.isEmpty()) {
                if (required) throw new InvalidArgument("'" + name + "' non pode estar baleiro.");
                return null;
            }
            if (stripped.length() > maxLength) {
                throw new InvalidArgument("'" + name + "' admite ata " + maxLength + " caracteres.");
            }
            return stripped;
        }

        int integer(String name, int min, int max, Integer defaultValue) {
            Object value = raw.get(name);
            if (value == null) {
                if (defaultValue == null) throw new InvalidArgument("Falta o parámetro obrigatorio '" + name + "'.");
                return defaultValue;
            }
            long number = integral(name, value);
            if (number < min || number > max) {
                throw new InvalidArgument("'" + name + "' debe ser un enteiro entre " + min + " e " + max
                        + " (recibido: " + value + ").");
            }
            return (int) number;
        }

        long id(String name) {
            Object value = raw.get(name);
            if (value == null) throw new InvalidArgument("Falta o parámetro obrigatorio '" + name + "'.");
            long number = integral(name, value);
            if (number < 1) throw new InvalidArgument("'" + name + "' debe ser un enteiro positivo.");
            return number;
        }

        private static long integral(String name, Object value) {
            if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
                return ((Number) value).longValue();
            }
            if (value instanceof BigInteger big && big.bitLength() < 63) {
                return big.longValue();
            }
            // 7.0 se acepta (en JSON es el mismo número que 7); 7.5 no.
            if (value instanceof Number number) {
                double d = number.doubleValue();
                if (Double.isFinite(d) && d == Math.rint(d) && Math.abs(d) < 1e15) return (long) d;
                throw new InvalidArgument("'" + name + "' debe ser un número enteiro, sen decimais (recibido: " + value + ").");
            }
            throw new InvalidArgument("'" + name + "' debe ser un número enteiro, non un texto (recibido: \"" + value + "\").");
        }
    }
}
